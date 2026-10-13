package com.hrmworkforce.backend.modules.auth.service;

import com.hrmworkforce.backend.modules.auth.repository.UserSessionRepository;
import com.hrmworkforce.backend.modules.auth.security.AuthProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

/**
 * Dọn bảng user_sessions mỗi đêm: xóa phiên đã hết hạn hoặc bị thu hồi quá app.auth.session-retention.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SessionCleanupJob {

    private final UserSessionRepository sessionRepository;
    private final AuthProperties authProperties;
    private final Clock clock;

    @Scheduled(cron = "${app.auth.session-cleanup-cron:0 0 3 * * *}")
    @Transactional
    public int cleanup() {
        Instant cutoff = clock.instant().minus(authProperties.sessionRetention());
        int deleted = sessionRepository.deleteExpiredOrRevokedBefore(cutoff);
        log.info("Session cleanup: deleted {} sessions expired or revoked before {}", deleted, cutoff);
        return deleted;
    }
}
