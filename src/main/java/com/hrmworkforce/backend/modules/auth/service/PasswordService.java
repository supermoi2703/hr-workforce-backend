package com.hrmworkforce.backend.modules.auth.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.common.web.ClientIpResolver;
import com.hrmworkforce.backend.infrastructure.redis.RedisRateLimiter;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.auth.enums.OtpPurpose;
import com.hrmworkforce.backend.modules.auth.enums.SessionRevokeReason;
import com.hrmworkforce.backend.modules.auth.event.PasswordChangedEvent;
import com.hrmworkforce.backend.modules.auth.security.OtpProperties;
import com.hrmworkforce.backend.modules.user.dto.UserAccount;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.service.UserAccountService;
import com.hrmworkforce.backend.modules.user.validation.PasswordPolicy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

/**
 * Quên mật khẩu (OTP qua email), đặt lại mật khẩu, đổi mật khẩu.
 * <ul>
 *     <li>Quên mật khẩu: chỉ tài khoản ACTIVE nhận mã; API luôn trả thành công (không lộ email).</li>
 *     <li>Đặt lại: thu hồi MỌI phiên. Đổi: giữ phiên hiện tại, thu hồi các phiên khác.</li>
 *     <li>Mật khẩu mới không được trùng mật khẩu hiện tại — kiểm tra SAU khi OTP đúng, để người không có mã
 *     không dò được mật khẩu hiện tại.</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PasswordService {

    private static final String RESET_IP_LIMIT_PREFIX = "ratelimit:" + OtpPurpose.PASSWORD_RESET.key() + ":ip:";
    private static final String CHANGE_LIMIT_PREFIX = "ratelimit:password-change:user:";
    private static final int CHANGE_LIMIT = 5;
    private static final Duration CHANGE_WINDOW = Duration.ofMinutes(15);
    private static final Duration HOUR = Duration.ofHours(1);

    private final OtpService otpService;
    private final AuthMailer mailer;
    private final UserAccountService userAccountService;
    private final SessionService sessionService;
    private final RedisRateLimiter rateLimiter;
    private final OtpProperties otpProperties;
    private final PasswordEncoder passwordEncoder;
    private final ApplicationEventPublisher eventPublisher;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    /** Gửi mã đặt lại mật khẩu nếu tài khoản tồn tại và ACTIVE; mọi trường hợp khác im lặng. */
    public void forgotPassword(String email, String clientIp) {
        checkIpLimit(clientIp);
        userAccountService.findByEmail(email)
                .filter(account -> account.status() == UserStatus.ACTIVE)
                .ifPresent(account -> {
                    OtpService.IssueResult result = otpService.issue(OtpPurpose.PASSWORD_RESET, account.id(), false);
                    if (result.status() == OtpService.IssueStatus.ISSUED) {
                        mailer.sendPasswordResetCode(account.email(), account.displayName(), result.code());
                        auditService.record(AuditEvent.of(AuditAction.PASSWORD_RESET_REQUESTED)
                                .self(account.id(), account.email()));
                    } else {
                        log.info("Password reset code for user {} not sent: {}", account.id(), result.status());
                    }
                });
    }

    /** Như changePassword: BCrypt chạy ngoài transaction, chỉ phần ghi DB nằm trong transaction. */
    public void resetPassword(String email, String otp, String newPassword, String clientIp) {
        checkIpLimit(clientIp);
        PasswordPolicy.validate(newPassword);

        Optional<UserAccount> found = userAccountService.findByEmail(email)
                .filter(account -> account.status() == UserStatus.ACTIVE);
        // Kiểm tra mã nhưng CHƯA xóa: nếu mật khẩu mới trùng mật khẩu cũ, người dùng còn dùng lại được mã
        if (found.isEmpty() || !otpService.verify(OtpPurpose.PASSWORD_RESET, found.get().id(), otp, false)) {
            throw new BusinessException(ErrorCode.INVALID_OTP);
        }
        UserAccount account = found.get();
        ensureNotReused(account, newPassword);
        String newHash = passwordEncoder.encode(newPassword);

        transactionTemplate.executeWithoutResult(status -> {
            Instant now = clock.instant();
            userAccountService.changePassword(account.id(), newHash, now);
            int revoked = sessionService.revokeAllForUser(account.id(), SessionRevokeReason.PASSWORD_CHANGED);

            log.info("User {} reset their password ({} sessions revoked)", account.id(), revoked);
            auditService.record(AuditEvent.of(AuditAction.PASSWORD_RESET)
                    .self(account.id(), account.email()).meta("sessionsRevoked", revoked));
            eventPublisher.publishEvent(new PasswordChangedEvent(
                    account.id(), account.email(), account.displayName(), now, clientIp));
        });
        // Xóa mã sau khi commit thành công (lỗi DB → mã còn dùng lại được)
        otpService.invalidate(OtpPurpose.PASSWORD_RESET, account.id());
    }

    /**
     * KHÔNG @Transactional ở cấp method: 2–3 lần BCrypt (mật khẩu hiện tại, trùng mật khẩu cũ, băm mật khẩu mới)
     * và audit khi sai chạy ngoài transaction để không giữ kết nối DB; chỉ phần ghi DB nằm trong transaction.
     *
     * @param currentRefreshToken cookie refresh_token của request (để giữ lại phiên hiện tại); null → thu hồi hết
     */
    public void changePassword(AuthenticatedUser actor, String currentPassword, String newPassword,
                               String currentRefreshToken, String clientIp) {
        if (!rateLimiter.tryAcquire(CHANGE_LIMIT_PREFIX + actor.userId(), CHANGE_LIMIT, CHANGE_WINDOW)) {
            throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS);
        }
        UserAccount account = userAccountService.findById(actor.userId())
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "User not found"));
        if (!account.hasPassword()) {
            throw new BusinessException(ErrorCode.NO_PASSWORD_SET);
        }
        if (!passwordMatches(currentPassword, account.passwordHash())) {
            // Có thể là access token bị đánh cắp đang dò mật khẩu → ghi lại (transaction riêng vì sắp rollback)
            auditService.recordIndependent(AuditEvent.of(AuditAction.PASSWORD_CHANGE_FAILED).failure()
                    .self(account.id(), account.email()).meta("reason", ErrorCode.CURRENT_PASSWORD_INCORRECT.getCode()));
            throw new BusinessException(ErrorCode.CURRENT_PASSWORD_INCORRECT);
        }
        PasswordPolicy.validate(newPassword);
        ensureNotReused(account, newPassword);
        String newHash = passwordEncoder.encode(newPassword);

        transactionTemplate.executeWithoutResult(status -> {
            Instant now = clock.instant();
            userAccountService.changePassword(account.id(), newHash, now);
            Optional<UUID> currentFamily = sessionService.findActiveFamilyId(account.id(), currentRefreshToken);
            int revoked = currentFamily
                    .map(family -> sessionService.revokeAllExceptFamily(
                            account.id(), family, SessionRevokeReason.PASSWORD_CHANGED))
                    .orElseGet(() -> sessionService.revokeAllForUser(account.id(), SessionRevokeReason.PASSWORD_CHANGED));

            log.info("User {} changed their password ({} other sessions revoked)", account.id(), revoked);
            auditService.record(AuditEvent.of(AuditAction.PASSWORD_CHANGED)
                    .self(account.id(), account.email()).meta("sessionsRevoked", revoked));
            // Phát trong transaction: listener AFTER_COMMIT gửi mail sau khi commit
            eventPublisher.publishEvent(new PasswordChangedEvent(
                    account.id(), account.email(), account.displayName(), now, clientIp));
        });
    }

    /** Gửi email thông báo sau khi transaction đổi mật khẩu đã commit. */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPasswordChanged(PasswordChangedEvent event) {
        mailer.sendPasswordChanged(event.email(), event.displayName(), event.changedAt(), event.ipAddress());
    }

    private void ensureNotReused(UserAccount account, String newPassword) {
        if (account.hasPassword() && passwordMatches(newPassword, account.passwordHash())) {
            throw new BusinessException(ErrorCode.PASSWORD_REUSED);
        }
    }

    /** Hash sai định dạng (vd insert tay thiếu {bcrypt}) → DelegatingPasswordEncoder ném lỗi; coi như không khớp. */
    private boolean passwordMatches(String rawPassword, String storedHash) {
        try {
            return passwordEncoder.matches(rawPassword, storedHash);
        } catch (IllegalArgumentException ex) {
            log.warn("Stored password hash has an unsupported format: {}", ex.getMessage());
            return false;
        }
    }

    private void checkIpLimit(String clientIp) {
        String ip = clientIp == null ? "unknown" : clientIp;
        if (!rateLimiter.tryAcquire(RESET_IP_LIMIT_PREFIX + ClientIpResolver.rateLimitBucket(ip), otpProperties.ipLimitPerHour(), HOUR)) {
            throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS);
        }
    }
}
