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
import com.hrmworkforce.backend.modules.auth.security.OtpProperties;
import com.hrmworkforce.backend.modules.user.dto.UserAccount;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.event.UserInvitedEvent;
import com.hrmworkforce.backend.modules.user.service.UserAccountService;
import com.hrmworkforce.backend.modules.user.service.UserAdminService;
import com.hrmworkforce.backend.modules.user.validation.PasswordPolicy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

/**
 * Kích hoạt tài khoản: gửi OTP khi tạo tài khoản / khi gửi lại, và kích hoạt bằng OTP + mật khẩu tự đặt.
 * <p>
 * Các API công khai (resend, activate) không làm lộ email nào tồn tại: mọi lỗi kích hoạt trả INVALID_OTP,
 * gửi lại công khai luôn trả thành công. Giới hạn theo IP để chặn spam mail và đoán OTP.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ActivationService {

    private static final String IP_LIMIT_PREFIX = "ratelimit:activation:ip:";
    private static final Duration HOUR = Duration.ofHours(1);

    private final OtpService otpService;
    private final AuthMailer mailer;
    private final UserAccountService userAccountService;
    private final UserAdminService userAdminService;
    private final RedisRateLimiter rateLimiter;
    private final OtpProperties properties;
    private final PasswordEncoder passwordEncoder;
    private final AuditService auditService;
    private final Clock clock;

    /**
     * Tài khoản vừa được tạo → gửi OTP. Chạy SAU KHI COMMIT: transaction tạo tài khoản rollback thì không gửi mail.
     * Lỗi (Redis, SMTP) chỉ ghi log; tài khoản vẫn PENDING và có thể gửi lại mã.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onUserInvited(UserInvitedEvent event) {
        try {
            userAccountService.findById(event.userId())
                    .filter(account -> account.status() == UserStatus.PENDING)
                    .ifPresent(account -> issueAndSend(account, true));
        } catch (RuntimeException ex) {
            log.error("Cannot issue activation code for new user {}", event.userId(), ex);
        }
    }

    /** HR gửi lại mã: không tính vào giới hạn theo giờ, nhưng vẫn phải chờ hết cooldown. */
    public void resendByHr(AuthenticatedUser actor, UUID userId) {
        userAdminService.ensureCanManage(actor, userId);
        UserAccount account = userAccountService.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "User not found"));
        if (account.status() != UserStatus.PENDING) {
            throw new BusinessException(ErrorCode.INVALID_STATUS_TRANSITION, "Account is not pending activation");
        }
        if (issueAndSend(account, true) == OtpService.IssueStatus.COOLDOWN) {
            throw new BusinessException(ErrorCode.ACTIVATION_RESEND_TOO_SOON);
        }
        auditService.record(AuditEvent.of(AuditAction.ACTIVATION_CODE_RESENT)
                .actor(actor).targetUser(account.id(), account.email()));
    }

    /**
     * Nhân viên tự yêu cầu gửi lại mã (API công khai). Luôn "thành công" với bên ngoài; chỉ gửi thật khi
     * tài khoản tồn tại, đang PENDING, hết cooldown và chưa vượt giới hạn theo giờ.
     */
    public void resendPublic(String email, String clientIp) {
        checkIpLimit(clientIp);
        userAccountService.findByEmail(email)
                .filter(account -> account.status() == UserStatus.PENDING)
                .ifPresent(account -> issueAndSend(account, false));
    }

    /**
     * Kích hoạt: kiểm tra mật khẩu TRƯỚC (mật khẩu yếu không làm mất lượt nhập OTP), rồi OTP, rồi PENDING → ACTIVE.
     */
    public void activate(String email, String otp, String rawPassword, String clientIp) {
        checkIpLimit(clientIp);
        PasswordPolicy.validate(rawPassword);

        Optional<UserAccount> found = userAccountService.findByEmail(email)
                .filter(account -> account.status() == UserStatus.PENDING);
        if (found.isEmpty() || !otpService.verify(OtpPurpose.ACTIVATION, found.get().id(), otp, true)) {
            throw new BusinessException(ErrorCode.INVALID_OTP);
        }

        UserAccount account = found.get();
        boolean activated = userAccountService.activate(account.id(), passwordEncoder.encode(rawPassword),
                clock.instant());
        if (!activated) {
            throw new BusinessException(ErrorCode.INVALID_OTP);
        }
        otpService.invalidate(OtpPurpose.ACTIVATION, account.id());
        log.info("User {} activated their account", account.id());
        auditService.record(AuditEvent.of(AuditAction.ACCOUNT_ACTIVATED)
                .self(account.id(), account.email()).meta("method", "OTP"));
    }

    private OtpService.IssueStatus issueAndSend(UserAccount account, boolean bypassHourlyLimit) {
        OtpService.IssueResult result = otpService.issue(OtpPurpose.ACTIVATION, account.id(), bypassHourlyLimit);
        if (result.status() == OtpService.IssueStatus.ISSUED) {
            mailer.sendActivationCode(account.email(), account.displayName(), result.code());
        } else {
            log.info("Activation code for user {} not sent: {}", account.id(), result.status());
        }
        return result.status();
    }

    private void checkIpLimit(String clientIp) {
        String ip = clientIp == null ? "unknown" : clientIp;
        if (!rateLimiter.tryAcquire(IP_LIMIT_PREFIX + ClientIpResolver.rateLimitBucket(ip), properties.ipLimitPerHour(), HOUR)) {
            throw new BusinessException(ErrorCode.TOO_MANY_REQUESTS);
        }
    }
}
