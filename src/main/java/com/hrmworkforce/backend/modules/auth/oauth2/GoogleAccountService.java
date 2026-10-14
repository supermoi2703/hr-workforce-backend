package com.hrmworkforce.backend.modules.auth.oauth2;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.auth.enums.OtpPurpose;
import com.hrmworkforce.backend.modules.auth.service.OtpService;
import com.hrmworkforce.backend.modules.user.dto.UserAccount;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.service.UserAccountService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

/**
 * Khớp tài khoản Google với tài khoản có sẵn (không tự tạo tài khoản):
 * <ol>
 *     <li>Google phải xác minh email ({@code email_verified = true}).</li>
 *     <li>Tìm theo {@code google_sub} (không đổi) trước, sau đó mới tìm theo email.</li>
 *     <li>Tài khoản đã liên kết với {@code sub} khác → xung đột.</li>
 *     <li>PENDING → tự kích hoạt (Google đã chứng minh chủ email); ACTIVE chưa liên kết → liên kết.</li>
 * </ol>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class GoogleAccountService {

    private final UserAccountService userAccountService;
    private final OtpService otpService;
    private final AuditService auditService;
    private final Clock clock;

    @Transactional
    public UserAccount resolve(String sub, String email, boolean emailVerified) {
        if (!emailVerified) {
            throw new BusinessException(ErrorCode.GOOGLE_EMAIL_NOT_VERIFIED);
        }
        UserAccount account = userAccountService.findByGoogleSub(sub)
                .or(() -> email == null ? Optional.empty() : userAccountService.findByEmail(email))
                .orElseThrow(() -> new BusinessException(ErrorCode.ACCOUNT_NOT_FOUND));
        ensureNotLinkedToOther(account, sub);

        if (account.status() == UserStatus.PENDING) {
            if (userAccountService.activateWithGoogle(account.id(), sub, clock.instant())) {
                otpService.invalidate(OtpPurpose.ACTIVATION, account.id());
                log.info("User {} activated via Google login", account.id());
                auditService.record(AuditEvent.of(AuditAction.ACCOUNT_ACTIVATED)
                        .self(account.id(), account.email()).meta("method", "GOOGLE"));
            }
            // Đọc lại: kích hoạt thành công, hoặc trạng thái vừa bị request khác đổi
            account = reload(account.id());
            ensureNotLinkedToOther(account, sub);
        }
        ensureActive(account);

        if (!account.hasGoogleLinked()) {
            // UPDATE ... WHERE google_sub IS NULL trả 0 → request khác vừa liên kết sub khác
            if (!userAccountService.linkGoogle(account.id(), sub)) {
                throw new BusinessException(ErrorCode.GOOGLE_ACCOUNT_CONFLICT);
            }
            log.info("User {} linked Google account", account.id());
            auditService.record(AuditEvent.of(AuditAction.GOOGLE_LINKED).self(account.id(), account.email()));
        }

        userAccountService.recordLogin(account.id(), clock.instant());
        return account;
    }

    private UserAccount reload(UUID id) {
        return userAccountService.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.ACCOUNT_NOT_FOUND));
    }

    private static void ensureNotLinkedToOther(UserAccount account, String sub) {
        if (account.hasGoogleLinked() && !account.googleSub().equals(sub)) {
            throw new BusinessException(ErrorCode.GOOGLE_ACCOUNT_CONFLICT);
        }
    }

    private static void ensureActive(UserAccount account) {
        switch (account.status()) {
            case ACTIVE -> {
            }
            case PENDING -> throw new BusinessException(ErrorCode.ACCOUNT_NOT_ACTIVATED);
            case LOCKED -> throw new BusinessException(ErrorCode.ACCOUNT_LOCKED);
            case DISABLED -> throw new BusinessException(ErrorCode.ACCOUNT_DISABLED);
        }
    }
}
