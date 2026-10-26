package com.hrmworkforce.backend.modules.audit.controller;

import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class AuditLogControllerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private AuditService auditService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @PersistenceContext
    private EntityManager entityManager;

    @Test
    void auditLogRequiresAuditReadPermission() throws Exception {
        User hr = users.create("auditapi.hr@test.com", UserStatus.ACTIVE, RoleCodes.HR);

        mockMvc.perform(get("/api/audit-logs").header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminCanFilterAndResultsAreNewestFirst() throws Exception {
        User admin = users.create("auditapi.admin@test.com", UserStatus.ACTIVE, RoleCodes.ADMIN);
        User target = users.create("auditapi.target@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        auditService.record(AuditEvent.of(AuditAction.USER_LOCKED).actor(admin.getId(), admin.getEmail())
                .targetUser(target.getId(), target.getEmail()).meta("seq", 1));
        auditService.record(AuditEvent.of(AuditAction.USER_UNLOCKED).actor(admin.getId(), admin.getEmail())
                .targetUser(target.getId(), target.getEmail()).meta("seq", 2));
        auditService.record(AuditEvent.of(AuditAction.LOGIN_SUCCESS).self(target.getId(), target.getEmail()));
        entityManager.flush(); // để câu UPDATE bằng JDBC thấy các dòng vừa ghi
        entityManager.clear();
        jdbcTemplate.update("update audit_logs set created_at = ? where action = 'USER_LOCKED'",
                Timestamp.from(Instant.now().minus(Duration.ofHours(2))));
        String bearer = tokens.bearer(admin);

        mockMvc.perform(get("/api/audit-logs").param("actorId", admin.getId().toString())
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content", hasSize(2)))
                .andExpect(jsonPath("$.data.content[0].action").value("USER_UNLOCKED"))
                .andExpect(jsonPath("$.data.content[1].action").value("USER_LOCKED"))
                .andExpect(jsonPath("$.data.content[0].actor.email").value("auditapi.admin@test.com"))
                .andExpect(jsonPath("$.data.content[0].target.label").value("auditapi.target@test.com"))
                .andExpect(jsonPath("$.data.content[0].metadata.seq").value(2));

        mockMvc.perform(get("/api/audit-logs").param("action", "LOGIN_SUCCESS")
                        .param("targetType", "USER").param("targetId", target.getId().toString())
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(jsonPath("$.data.content", hasSize(1)))
                .andExpect(jsonPath("$.data.content[0].category").value("AUTHENTICATION"));

        mockMvc.perform(get("/api/audit-logs").param("actorId", admin.getId().toString())
                        .param("from", Instant.now().minus(Duration.ofHours(1)).toString())
                        .header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(jsonPath("$.data.content", hasSize(1)))
                .andExpect(jsonPath("$.data.content[0].action").value("USER_UNLOCKED"));

        mockMvc.perform(get("/api/audit-logs").param("size", "1").header(HttpHeaders.AUTHORIZATION, bearer))
                .andExpect(jsonPath("$.data.content", hasSize(1)))
                .andExpect(jsonPath("$.data.totalElements").value(3));
    }

    @Test
    void sortingByOtherColumnsIsRejected() throws Exception {
        User admin = users.create("auditapi.sort@test.com", UserStatus.ACTIVE, RoleCodes.ADMIN);

        mockMvc.perform(get("/api/audit-logs").param("sort", "actorEmail,asc")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SORT_PROPERTY"));
    }

    @Test
    void myActivityShowsOnlyMyEventsWithoutAdminIdentity() throws Exception {
        User me = users.create("auditapi.me@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        User other = users.create("auditapi.other@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        auditService.record(AuditEvent.of(AuditAction.LOGIN_SUCCESS).self(me.getId(), me.getEmail()));
        auditService.record(AuditEvent.of(AuditAction.USER_ROLES_CHANGED)
                .actor(other.getId(), "secret.admin@test.com").targetUser(me.getId(), me.getEmail()));
        auditService.record(AuditEvent.of(AuditAction.USER_CREATED) // không selfVisible
                .actor(other.getId(), "secret.admin@test.com").targetUser(me.getId(), me.getEmail()));
        auditService.record(AuditEvent.of(AuditAction.LOGIN_SUCCESS).self(other.getId(), other.getEmail()));

        mockMvc.perform(get("/api/auth/activity").header(HttpHeaders.AUTHORIZATION, tokens.bearer(me)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content", hasSize(2)))
                .andExpect(jsonPath("$.data.content[*].action").value(
                        org.hamcrest.Matchers.containsInAnyOrder("LOGIN_SUCCESS", "USER_ROLES_CHANGED")))
                .andExpect(content().string(not(containsString("secret.admin@test.com"))))
                .andExpect(jsonPath("$.data.content[0].metadata").doesNotExist());
    }
}
