package com.hrmworkforce.backend.modules.audit.service;

import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.dto.response.AuditLogResponse;
import com.hrmworkforce.backend.modules.audit.entity.AuditLog;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditCategory;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.repository.AuditLogRepository;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AuditServiceTest extends AbstractIntegrationTest {

    @Autowired
    private AuditService auditService;
    @Autowired
    private AuditLogRepository repository;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @AfterEach
    void resetContexts() {
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.clearContext();
    }

    @Test
    void recordIsRolledBackTogetherWithTheBusinessTransaction() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            auditService.record(AuditEvent.of(AuditAction.USER_LOCKED));
            status.setRollbackOnly();
        });

        assertThat(repository.count()).isZero();
    }

    @Test
    void recordIndependentSurvivesRollbackOfTheCaller() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            auditService.recordIndependent(AuditEvent.of(AuditAction.LOGIN_FAILED).failure());
            status.setRollbackOnly();
        });

        assertThat(repository.findAll()).singleElement()
                .satisfies(log -> assertThat(log.getAction()).isEqualTo(AuditAction.LOGIN_FAILED));
    }

    @Test
    void ipAndCleanedUserAgentAreTakenFromTheCurrentRequest() {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("203.0.113.9");
        request.addHeader(HttpHeaders.USER_AGENT, "Evil\r\nFAKE LOG LINE " + "x".repeat(600));
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

        auditService.record(AuditEvent.of(AuditAction.LOGIN_SUCCESS));

        AuditLog log = repository.findAll().getFirst();
        assertThat(log.getIpAddress()).isEqualTo("203.0.113.9");
        assertThat(log.getUserAgent()).hasSize(512).doesNotContain("\r").doesNotContain("\n");
        assertThat(log.getCategory()).isEqualTo(AuditCategory.AUTHENTICATION);
    }

    @Test
    void outsideARequestIpAndUserAgentAreNull() {
        // Spring Test gắn sẵn một MockHttpServletRequest cho mỗi test → bỏ đi để giả lập job / luồng async
        RequestContextHolder.resetRequestAttributes();

        auditService.record(AuditEvent.of(AuditAction.ROLE_DELETED).targetRole("TEMP"));

        AuditLog log = repository.findAll().getFirst();
        assertThat(log.getIpAddress()).isNull();
        assertThat(log.getUserAgent()).isNull();
        assertThat(log.getCategory()).isEqualTo(AuditCategory.ADMINISTRATION);
    }

    @Test
    void actorDefaultsToTheAuthenticatedUser() {
        UUID adminId = UUID.randomUUID();
        AuthenticatedUser admin = new AuthenticatedUser(adminId, "admin@test.com", Set.of("ADMIN"), Set.of());
        SecurityContextHolder.getContext().setAuthentication(new TestingAuthenticationToken(admin, null));

        auditService.record(AuditEvent.of(AuditAction.ROLE_CREATED).targetRole("AUDITOR"));

        AuditLog log = repository.findAll().getFirst();
        assertThat(log.getActorId()).isEqualTo(adminId);
        assertThat(log.getActorEmail()).isEqualTo("admin@test.com");
    }

    @Test
    void metadataIsStoredAsJsonAndReadBack() {
        UUID userId = UUID.randomUUID();
        auditService.record(AuditEvent.of(AuditAction.USER_ROLES_CHANGED)
                .targetUser(userId, "target@test.com")
                .meta("from", List.of("EMPLOYEE"))
                .meta("to", List.of("EMPLOYEE", "MANAGER"))
                .meta("ignored", null));

        AuditLogResponse response = auditService.search(
                new AuditService.AuditSearchCriteria(null, null, null, null, userId.toString(), null, null),
                PageRequest.of(0, 10)).getContent().getFirst();
        assertThat(response.metadata())
                .containsEntry("from", List.of("EMPLOYEE"))
                .containsEntry("to", List.of("EMPLOYEE", "MANAGER"))
                .doesNotContainKey("ignored");
        assertThat(response.target().label()).isEqualTo("target@test.com");
    }

    @Test
    void employeeTargetIsTheSubjectAndOtherTargetsNameTheirOwn() {
        UUID employee = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        auditService.record(AuditEvent.of(AuditAction.EMPLOYEE_UPDATED)
                .target(AuditTargetType.EMPLOYEE, employee.toString(), "NV00001"));
        auditService.record(AuditEvent.of(AuditAction.CONTRACT_ENDED)
                .target(AuditTargetType.CONTRACT, UUID.randomUUID().toString(), "HD-1").subjectEmployee(employee));
        auditService.record(AuditEvent.of(AuditAction.CONTRACT_ENDED)
                .target(AuditTargetType.CONTRACT, UUID.randomUUID().toString(), "HD-2").subjectEmployee(other));
        auditService.record(AuditEvent.of(AuditAction.LOGIN_SUCCESS));

        assertThat(auditService.employeeHistory(employee,
                List.of(AuditAction.EMPLOYEE_UPDATED, AuditAction.CONTRACT_ENDED), PageRequest.of(0, 10)))
                .extracting(AuditLogResponse::action)
                .containsExactlyInAnyOrder(AuditAction.EMPLOYEE_UPDATED, AuditAction.CONTRACT_ENDED);
        assertThat(auditService.employeeHistory(employee, List.of(AuditAction.EMPLOYEE_UPDATED),
                PageRequest.of(0, 10)).getTotalElements()).isEqualTo(1);
    }

    @Test
    void rowsCannotBeUpdatedButCanBeDeletedByTheCleanupJob() {
        auditService.record(AuditEvent.of(AuditAction.LOGIN_SUCCESS));

        assertThatThrownBy(() -> jdbcTemplate.update("update audit_logs set actor_email = 'giả mạo'"))
                .hasMessageContaining("audit_logs is append-only");
        assertThat(jdbcTemplate.update("delete from audit_logs")).isEqualTo(1);
    }

    @Test
    void everyActionHasACategory() {
        for (AuditAction action : AuditAction.values()) {
            assertThat(action.getCategory()).as(action.name()).isNotNull();
        }
    }
}
