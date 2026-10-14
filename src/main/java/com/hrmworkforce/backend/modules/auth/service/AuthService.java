package com.hrmworkforce.backend.modules.auth.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.auth.dto.request.LoginRequest;
import com.hrmworkforce.backend.modules.auth.dto.response.AuthResponse;
import com.hrmworkforce.backend.modules.auth.dto.response.MeResponse;
import com.hrmworkforce.backend.modules.auth.enums.SessionRevokeReason;
import com.hrmworkforce.backend.modules.auth.security.JwtProperties;
import com.hrmworkforce.backend.modules.auth.security.JwtService;
import com.hrmworkforce.backend.modules.user.dto.UserAccount;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.modules.user.service.UserAccountService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Optional;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Luồng đăng nhập / refresh / đăng xuất. Đây là nơi duy nhất trong module auth ném BusinessException.
 */
@Slf4j
@Service
public class AuthService {

    private static final String TOKEN_TYPE = "Bearer";

    private final UserAccountService userAccountService;
    private final RolePermissionService rolePermissionService;
    private final SessionService sessionService;
    private final LoginRateLimiter loginRateLimiter;
    private final JwtService jwtService;
    private final JwtProperties jwtProperties;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    /**
     * Hash giả để vẫn chạy BCrypt khi email không tồn tại: thời gian phản hồi như nhau,
     * kẻ tấn công không đo được email nào có trong hệ thống.
     */
    private final String dummyPasswordHash;

    public AuthService(UserAccountService userAccountService, RolePermissionService rolePermissionService,
                       SessionService sessionService, LoginRateLimiter loginRateLimiter, JwtService jwtService,
                       JwtProperties jwtProperties, PasswordEncoder passwordEncoder, Clock clock) {
        this.userAccountService = userAccountService;
        this.rolePermissionService = rolePermissionService;
        this.sessionService = sessionService;
        this.loginRateLimiter = loginRateLimiter;
        this.jwtService = jwtService;
        this.jwtProperties = jwtProperties;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.dummyPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public AuthResult login(LoginRequest request, String ipAddress, String userAgent) {
        // Chặn TRƯỚC BCrypt: bị giới hạn thì 429 ngay, không tốn CPU, không cho biết mật khẩu đúng hay sai
        loginRateLimiter.ensureAllowed(request.email(), ipAddress);

        Optional<UserAccount> found = userAccountService.findByEmail(request.email().trim());
        String storedHash = found.filter(UserAccount::hasPassword)
                .map(UserAccount::passwordHash)
                .orElse(dummyPasswordHash);

        boolean passwordMatches = passwordMatches(request.password(), storedHash);
        if (found.isEmpty() || !found.get().hasPassword() || !passwordMatches) {
            // Đếm cả email không tồn tại; Redis không thuộc transaction nên rollback không xóa bộ đếm
            loginRateLimiter.recordFailure(request.email(), ipAddress);
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }
        loginRateLimiter.recordSuccess(request.email());

        UserAccount account = found.get();
        // Chỉ tiết lộ trạng thái tài khoản khi mật khẩu đã đúng
        ensureActive(account.status());

        if (passwordEncoder.upgradeEncoding(storedHash)) {
            userAccountService.upgradePasswordHash(account.id(), passwordEncoder.encode(request.password()));
        }
        userAccountService.recordLogin(account.id(), clock.instant());

        String rawRefreshToken = sessionService.create(account.id(), ipAddress, userAgent);
        return issue(account, rawRefreshToken);
    }

    /**
     * Tạo phiên sau khi đăng nhập Google thành công (tài khoản đã được GoogleAccountService kiểm tra).
     * Chỉ trả refresh token: frontend gọi /refresh ngay sau redirect để lấy access token.
     */
    @Transactional
    public String createSessionForOAuth2(UUID userId, String ipAddress, String userAgent) {
        return sessionService.create(userId, ipAddress, userAgent);
    }

    /**
     * noRollbackFor: khi phát hiện reuse hoặc tài khoản không còn ACTIVE, việc thu hồi họ phiên
     * phải được lưu dù method ném lỗi.
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public AuthResult refresh(String rawRefreshToken, String ipAddress, String userAgent) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        RotationResult result = sessionService.rotate(rawRefreshToken, ipAddress, userAgent);
        switch (result.status()) {
            case OK -> {
                // tiếp tục bên dưới
            }
            case ROTATED_WITHIN_GRACE -> throw new BusinessException(ErrorCode.REFRESH_TOKEN_ROTATED);
            case REUSE_DETECTED -> {
                log.warn("Refresh token reuse detected: userId={}, familyId={}. Session family revoked.",
                        result.userId(), result.familyId());
                throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
            }
            case NOT_FOUND, EXPIRED, REVOKED -> throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        // Đọc lại tài khoản từ DB: thay đổi role/trạng thái có hiệu lực ngay ở lần refresh này
        Optional<UserAccount> found = userAccountService.findById(result.userId());
        if (found.isEmpty()) {
            sessionService.revokeFamily(result.familyId(), SessionRevokeReason.ACCOUNT_INACTIVE);
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }
        UserAccount account = found.get();
        if (account.status() != UserStatus.ACTIVE) {
            sessionService.revokeFamily(result.familyId(), SessionRevokeReason.ACCOUNT_INACTIVE);
            ensureActive(account.status());
        }

        return issue(account, result.newRawToken());
    }

    /** Idempotent: không có cookie hoặc token đã hết hiệu lực vẫn coi là đăng xuất thành công. */
    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            sessionService.revokeByToken(rawRefreshToken, SessionRevokeReason.LOGOUT);
        }
    }

    /**
     * Thu hồi mọi refresh token của user. Access token đang dùng trên các thiết bị khác
     * vẫn hợp lệ tối đa 15 phút (đã chấp nhận, không dùng token_version).
     */
    @Transactional
    public void logoutAll(UUID userId) {
        int revoked = sessionService.revokeAllForUser(userId, SessionRevokeReason.LOGOUT_ALL);
        log.info("User {} logged out from all devices ({} sessions revoked)", userId, revoked);
    }

    private AuthResult issue(UserAccount account, String rawRefreshToken) {
        JwtService.IssuedToken accessToken = jwtService.issueAccessToken(
                account.id(), account.email(), account.roles());
        MeResponse user = new MeResponse(
                account.id(),
                account.email(),
                account.displayName(),
                account.status(),
                new TreeSet<>(account.roles()),
                new TreeSet<>(rolePermissionService.getPermissionCodes(account.roles())));
        AuthResponse response = new AuthResponse(
                accessToken.value(), TOKEN_TYPE, jwtProperties.accessTokenTtl().toSeconds(), user);
        return new AuthResult(response, rawRefreshToken);
    }

    private void ensureActive(UserStatus status) {
        switch (status) {
            case ACTIVE -> {
            }
            case PENDING -> throw new BusinessException(ErrorCode.ACCOUNT_NOT_ACTIVATED);
            case LOCKED -> throw new BusinessException(ErrorCode.ACCOUNT_LOCKED);
            case DISABLED -> throw new BusinessException(ErrorCode.ACCOUNT_DISABLED);
        }
    }

    /** Hash thiếu tiền tố {id} (ví dụ insert tay sai) → DelegatingPasswordEncoder ném lỗi; coi như sai mật khẩu. */
    private boolean passwordMatches(String rawPassword, String storedHash) {
        try {
            return passwordEncoder.matches(rawPassword, storedHash);
        } catch (IllegalArgumentException ex) {
            log.warn("Stored password hash has an unsupported format: {}", ex.getMessage());
            return false;
        }
    }
}
