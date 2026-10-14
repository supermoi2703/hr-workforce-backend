package com.hrmworkforce.backend.modules.audit.service;

import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.repository.AuditLogRepository;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/** Mặc định: AUTHENTICATION giữ 180 ngày, ACCOUNT / ADMINISTRATION giữ 365 ngày. */
class AuditCleanupJobTest extends AbstractIntegrationTest {

    @Autowired
    private AuditCleanupJob cleanupJob;
    @Autowired
    private AuditService auditService;
    @Autowired
    private AuditLogRepository repository;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void deletesEntriesPastTheRetentionOfTheirCategory() {
        record(AuditAction.LOGIN_SUCCESS, 200);   // AUTHENTICATION quá 180 ngày → xóa
        record(AuditAction.LOGIN_SUCCESS, 10);    // giữ
        record(AuditAction.USER_LOCKED, 200);     // ADMINISTRATION chưa quá 365 ngày → giữ
        record(AuditAction.USER_LOCKED, 400);     // xóa
        record(AuditAction.PASSWORD_CHANGED, 400); // ACCOUNT quá 365 ngày → xóa

        assertThat(cleanupJob.cleanup()).isEqualTo(3);
        assertThat(repository.findAll())
                .extracting(log -> log.getAction() + "/" + ageInDays(log.getCreatedAt()))
                .containsExactlyInAnyOrder("LOGIN_SUCCESS/10", "USER_LOCKED/200");
    }

    private void record(AuditAction action, int daysAgo) {
        auditService.record(AuditEvent.of(action).meta("daysAgo", daysAgo));
        jdbcTemplate.update("update audit_logs set created_at = ? where metadata ->> 'daysAgo' = ? and action = ?",
                Timestamp.from(Instant.now().minus(Duration.ofDays(daysAgo))), String.valueOf(daysAgo), action.name());
    }

    private static long ageInDays(Instant createdAt) {
        return Math.round(Duration.between(createdAt, Instant.now()).toHours() / 24.0);
    }
}
