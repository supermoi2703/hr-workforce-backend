package com.hrmworkforce.backend.modules.auth.service;

import com.hrmworkforce.backend.modules.auth.enums.SessionRevokeReason;
import com.hrmworkforce.backend.modules.user.event.UserAccessRevokedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Tài khoản bị khóa / vô hiệu hóa → thu hồi mọi refresh token. Chạy đồng bộ trong transaction của
 * thao tác đổi trạng thái: nếu đổi trạng thái rollback thì việc thu hồi cũng rollback.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class UserAccessRevokedListener {

    private final SessionService sessionService;

    @EventListener
    public void onUserAccessRevoked(UserAccessRevokedEvent event) {
        int revoked = sessionService.revokeAllForUser(event.userId(), SessionRevokeReason.ACCOUNT_INACTIVE);
        log.info("Revoked {} sessions of user {} after account access was revoked", revoked, event.userId());
    }
}
