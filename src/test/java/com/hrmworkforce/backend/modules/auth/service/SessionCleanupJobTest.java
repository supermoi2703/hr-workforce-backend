package com.hrmworkforce.backend.modules.auth.service;

import com.hrmworkforce.backend.modules.auth.entity.UserSession;
import com.hrmworkforce.backend.modules.auth.enums.SessionRevokeReason;
import com.hrmworkforce.backend.modules.auth.repository.UserSessionRepository;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestUserFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@Transactional
class SessionCleanupJobTest extends AbstractIntegrationTest {

    @Autowired
    private SessionCleanupJob cleanupJob;
    @Autowired
    private UserSessionRepository sessionRepository;
    @Autowired
    private TestUserFactory users;

    @Test
    void deletesOnlySessionsExpiredOrRevokedLongAgo() {
        User user = users.create("cleanup@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        Instant now = Instant.now();

        UserSession expiredLongAgo = save(user, now.minus(Duration.ofDays(40)), null);
        UserSession revokedLongAgo = save(user, now.plus(Duration.ofDays(1)), now.minus(Duration.ofDays(31)));
        UserSession expiredRecently = save(user, now.minus(Duration.ofDays(2)), null);
        UserSession revokedRecently = save(user, now.plus(Duration.ofDays(1)), now.minus(Duration.ofDays(1)));
        UserSession active = save(user, now.plus(Duration.ofDays(7)), null);

        int deleted = cleanupJob.cleanup();

        assertThat(deleted).isEqualTo(2);
        assertThat(sessionRepository.findById(expiredLongAgo.getId())).isEmpty();
        assertThat(sessionRepository.findById(revokedLongAgo.getId())).isEmpty();
        assertThat(sessionRepository.findById(expiredRecently.getId())).isPresent();
        assertThat(sessionRepository.findById(revokedRecently.getId())).isPresent();
        assertThat(sessionRepository.findById(active.getId())).isPresent();
    }

    private UserSession save(User user, Instant expiresAt, Instant revokedAt) {
        UserSession session = new UserSession();
        session.setUserId(user.getId());
        session.setFamilyId(UUID.randomUUID());
        session.setTokenHash(UUID.randomUUID().toString().replace("-", "") + "00000000000000000000000000000000");
        session.setExpiresAt(expiresAt);
        session.setRevokedAt(revokedAt);
        session.setRevokedReason(revokedAt == null ? null : SessionRevokeReason.LOGOUT);
        return sessionRepository.saveAndFlush(session);
    }
}
