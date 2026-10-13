package com.hrmworkforce.backend.modules.auth.service;

import com.hrmworkforce.backend.modules.auth.enums.SessionRevokeReason;
import com.hrmworkforce.backend.modules.user.event.UserAccessRevokedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Tài khoản bị khóa / vô hiệu hóa → thu hồi mọi refresh token và hủy OTP kích hoạt (nếu tài khoản còn PENDING).
 * Thu hồi phiên chạy đồng bộ trong transaction của thao tác đổi trạng thái: nếu đổi trạng thái rollback thì việc
 * thu hồi cũng rollback. (Xóa OTP trên Redis không rollback được, nhưng vô hại: kích hoạt luôn yêu cầu PENDING.)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UserAccessRevokedListener {

    private final SessionService sessionService;
    private final ActivationOtpService activationOtpService;

    @EventListener
    public void onUserAccessRevoked(UserAccessRevokedEvent event) {
        int revoked = sessionService.revokeAllForUser(event.userId(), SessionRevokeReason.ACCOUNT_INACTIVE);
        activationOtpService.invalidate(event.userId());
        log.info("Revoked {} sessions of user {} after account access was revoked", revoked, event.userId());
    }
}
