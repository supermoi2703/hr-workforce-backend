package com.hrmworkforce.backend.modules.auth.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.common.util.EmailUtils;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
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
import com.hrmworkforce.backend.modules.user.service.UserAdminService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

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
    private static final String METHOD_PASSWORD = "PASSWORD";
    private static final String METHOD_GOOGLE = "GOOGLE";

    private final UserAccountService userAccountService;
    private final UserAdminService userAdminService;
    private final RolePermissionService rolePermissionService;
    private final SessionService sessionService;
    private final LoginRateLimiter loginRateLimiter;
    private final AuditService auditService;
    private final JwtService jwtService;
    private final JwtProperties jwtProperties;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;
    private final TransactionTemplate successTransaction;

    /**
     * Hash giả để vẫn chạy BCrypt khi email không tồn tại: thời gian phản hồi như nhau,
     * kẻ tấn công không đo được email nào có trong hệ thống.
     */
    private final String dummyPasswordHash;

    public AuthService(UserAccountService userAccountService, UserAdminService userAdminService,
                       RolePermissionService rolePermissionService, SessionService sessionService,
                       LoginRateLimiter loginRateLimiter, AuditService auditService, JwtService jwtService,
                       JwtProperties jwtProperties, PasswordEncoder passwordEncoder, Clock clock,
                       PlatformTransactionManager transactionManager) {
        this.userAccountService = userAccountService;
        this.userAdminService = userAdminService;
        this.rolePermissionService = rolePermissionService;
        this.sessionService = sessionService;
        this.loginRateLimiter = loginRateLimiter;
        this.auditService = auditService;
        this.jwtService = jwtService;
        this.jwtProperties = jwtProperties;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
        this.successTransaction = new TransactionTemplate(transactionManager);
        this.dummyPasswordHash = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    /**
     * KHÔNG @Transactional ở cấp method: BCrypt (~100ms) và audit khi sai chạy NGOÀI transaction, nên không giữ
     * kết nối DB trong lúc băm, và recordIndependent không phải xin kết nối thứ hai. Nếu không, vài lần đăng nhập
     * sai đồng thời đủ làm cạn pool kết nối → mọi API khác phải chờ (một kiểu DoS).
     * Chỉ nhánh thành công mới mở transaction (successTransaction).
     */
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
            Optional<LoginRateLimiter.LockoutStarted> lockout =
                    loginRateLimiter.recordFailure(request.email(), ipAddress);
            String reason = found.isEmpty() ? "UNKNOWN_EMAIL" : !found.get().hasPassword() ? "NO_PASSWORD" : "BAD_PASSWORD";
            auditService.recordIndependent(loginFailure(AuditAction.LOGIN_FAILED, found, request.email())
                    .meta("reason", reason));
            // Chỉ ghi 1 lần lúc bắt đầu bị chặn (không ghi mỗi request bị 429 → spam không làm phình bảng audit)
            lockout.ifPresent(started -> auditService.recordIndependent(
                    loginFailure(AuditAction.LOGIN_LOCKED_OUT, found, request.email())
                            .meta("scope", started.scope().name())
                            .meta("retryAfterSeconds", started.retryAfter().toSeconds())));
            throw new BusinessException(ErrorCode.INVALID_CREDENTIALS);
        }
        loginRateLimiter.recordSuccess(request.email());

        UserAccount account = found.get();
        // Chỉ tiết lộ trạng thái tài khoản khi mật khẩu đã đúng
        if (account.status() != UserStatus.ACTIVE) {
            auditService.recordIndependent(loginFailure(AuditAction.LOGIN_FAILED, found, request.email())
                    .meta("reason", account.status().name()));
            ensureActive(account.status());
        }

        // Băm lại (nếu thuật toán cũ) trước khi mở transaction, cũng để không giữ kết nối lúc BCrypt chạy
        String upgradedHash = passwordEncoder.upgradeEncoding(storedHash)
                ? passwordEncoder.encode(request.password()) : null;

        return successTransaction.execute(status -> {
            if (upgradedHash != null) {
                userAccountService.upgradePasswordHash(account.id(), upgradedHash);
            }
            userAccountService.recordLogin(account.id(), clock.instant());
            String rawRefreshToken = sessionService.create(account.id(), ipAddress, userAgent);
            auditService.record(AuditEvent.of(AuditAction.LOGIN_SUCCESS)
                    .self(account.id(), account.email()).meta("method", METHOD_PASSWORD));
            return issue(account, rawRefreshToken);
        });
    }

    /**
     * Tạo phiên sau khi đăng nhập Google thành công (tài khoản đã được GoogleAccountService kiểm tra).
     * Chỉ trả refresh token: frontend gọi /refresh ngay sau redirect để lấy access token.
     */
    @Transactional
    public String createSessionForOAuth2(UUID userId, String email, String ipAddress, String userAgent) {
        String rawRefreshToken = sessionService.create(userId, ipAddress, userAgent);
        auditService.record(AuditEvent.of(AuditAction.LOGIN_SUCCESS).self(userId, email).meta("method", METHOD_GOOGLE));
        return rawRefreshToken;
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
                String email = userAccountService.findById(result.userId()).map(UserAccount::email).orElse(null);
                // record (chung transaction): noRollbackFor nên transaction vẫn commit, không cần kết nối thứ hai
                auditService.record(AuditEvent.of(AuditAction.REFRESH_TOKEN_REUSE_DETECTED).failure()
                        .targetUser(result.userId(), email).meta("familyId", result.familyId()));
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
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            return;
        }
        // /logout chỉ có cookie (không có access token) → lấy user từ phiên vừa thu hồi
        sessionService.revokeByToken(rawRefreshToken, SessionRevokeReason.LOGOUT).ifPresent(userId -> {
            String email = userAccountService.findById(userId).map(UserAccount::email).orElse(null);
            auditService.record(AuditEvent.of(AuditAction.LOGOUT).self(userId, email));
        });
    }

    /**
     * Thu hồi mọi refresh token của user. Access token đang dùng trên các thiết bị khác
     * vẫn hợp lệ tối đa 15 phút (đã chấp nhận, không dùng token_version).
     */
    @Transactional
    public void logoutAll(AuthenticatedUser user) {
        int revoked = sessionService.revokeAllForUser(user.userId(), SessionRevokeReason.LOGOUT_ALL);
        log.info("User {} logged out from all devices ({} sessions revoked)", user.userId(), revoked);
        auditService.record(AuditEvent.of(AuditAction.LOGOUT_ALL)
                .self(user.userId(), user.email()).meta("sessionsRevoked", revoked));
    }

    /** Đăng xuất một thiết bị của chính mình. @return false nếu phiên không thuộc user / đã hết hiệu lực */
    @Transactional
    public boolean revokeOwnSession(AuthenticatedUser user, UUID sessionId) {
        boolean revoked = sessionService.revokeOwnSession(user.userId(), sessionId, SessionRevokeReason.LOGOUT);
        if (revoked) {
            auditService.record(AuditEvent.of(AuditAction.SESSION_REVOKED)
                    .self(user.userId(), user.email()).meta("sessionId", sessionId));
        }
        return revoked;
    }

    /** Admin buộc user đăng xuất khỏi mọi thiết bị (cùng quy tắc bảo vệ như khóa tài khoản). */
    @Transactional
    public int forceLogout(AuthenticatedUser actor, UUID userId) {
        userAdminService.ensureCanManage(actor, userId);
        int revoked = sessionService.revokeAllForUser(userId, SessionRevokeReason.FORCED_BY_ADMIN);
        log.info("User {} forced user {} to sign out ({} sessions revoked)", actor.userId(), userId, revoked);
        String email = userAccountService.findById(userId).map(UserAccount::email).orElse(null);
        auditService.record(AuditEvent.of(AuditAction.SESSIONS_REVOKED_BY_ADMIN)
                .actor(actor).targetUser(userId, email).meta("sessionsRevoked", revoked));
        return revoked;
    }

    /** Sự kiện đăng nhập thất bại: biết tài khoản thì target = tài khoản đó, không thì lưu email đã gõ. */
    private static AuditEvent loginFailure(AuditAction action, Optional<UserAccount> found, String attemptedEmail) {
        AuditEvent event = AuditEvent.of(action).failure().meta("method", METHOD_PASSWORD);
        return found.map(account -> event.self(account.id(), account.email()))
                .orElseGet(() -> event.meta("attemptedEmail", EmailUtils.normalize(attemptedEmail)));
    }

    private AuthResult issue(UserAccount account, String rawRefreshToken) {
        JwtService.IssuedToken accessToken = jwtService.issueAccessToken(
                account.id(), account.email(), account.roles(), account.employeeId());
        MeResponse user = new MeResponse(
                account.id(),
                account.email(),
                account.displayName(),
                account.status(),
                new TreeSet<>(account.roles()),
                new TreeSet<>(rolePermissionService.getPermissionCodes(account.roles())),
                account.employeeId());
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
