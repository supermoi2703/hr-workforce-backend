package com.hrmworkforce.backend.modules.user.controller;

import com.hrmworkforce.backend.modules.audit.entity.AuditLog;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.repository.AuditLogRepository;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class AdminAuditIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private AuditLogRepository auditRepository;

    @Test
    void lockIsAuditedWithActorTargetAndTransition() throws Exception {
        User admin = users.create("audit.admin1@test.com", UserStatus.ACTIVE, RoleCodes.ADMIN);
        User target = users.create("audit.target1@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        mockMvc.perform(post("/api/users/{id}/lock", target.getId())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(status().isOk());

        AuditLog log = single(AuditAction.USER_LOCKED);
        assertThat(log.getActorId()).isEqualTo(admin.getId());
        assertThat(log.getActorEmail()).isEqualTo("audit.admin1@test.com");
        assertThat(log.getTargetType()).isEqualTo(AuditTargetType.USER);
        assertThat(log.getTargetLabel()).isEqualTo("audit.target1@test.com");
        assertThat(log.getMetadata()).contains("ACTIVE").contains("LOCKED");
    }

    @Test
    void roleAssignmentIsAuditedWithBeforeAndAfter() throws Exception {
        User admin = users.create("audit.admin2@test.com", UserStatus.ACTIVE, RoleCodes.ADMIN);
        User target = users.create("audit.target2@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        mockMvc.perform(put("/api/users/{id}/roles", target.getId())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\":[\"EMPLOYEE\",\"MANAGER\"]}"))
                .andExpect(status().isOk());

        AuditLog log = single(AuditAction.USER_ROLES_CHANGED);
        assertThat(log.getMetadata()).contains("from").contains("MANAGER");
    }

    @Test
    void roleUpdateRecordsAddedAndRemovedPermissions() throws Exception {
        User admin = users.create("audit.admin3@test.com", UserStatus.ACTIVE, RoleCodes.ADMIN);
        String bearer = tokens.bearer(admin);
        mockMvc.perform(post("/api/roles").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"AUDIT_TMP\",\"name\":\"Tmp\",\"permissionCodes\":[\"user:read\"]}"))
                .andExpect(status().is2xxSuccessful());

        mockMvc.perform(put("/api/roles/AUDIT_TMP").header(HttpHeaders.AUTHORIZATION, bearer)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Tmp\",\"permissionCodes\":[\"role:read\"]}"))
                .andExpect(status().isOk());

        AuditLog created = single(AuditAction.ROLE_CREATED);
        assertThat(created.getActorId()).isEqualTo(admin.getId()); // lấy từ người đang đăng nhập
        AuditLog updated = single(AuditAction.ROLE_UPDATED);
        assertThat(updated.getTargetId()).isEqualTo("AUDIT_TMP");
        assertThat(updated.getMetadata()).contains("added").contains("role:read").contains("removed").contains("user:read");
    }

    @Test
    void rejectedActionsAreNotAudited() throws Exception {
        User hr = users.create("audit.hr@test.com", UserStatus.ACTIVE, RoleCodes.HR);
        User admin = users.create("audit.admin4@test.com", UserStatus.ACTIVE, RoleCodes.ADMIN);
        User locked = users.create("audit.locked4@test.com", UserStatus.LOCKED, RoleCodes.EMPLOYEE);

        // HR không được khóa ADMIN → 403; khóa tài khoản đã LOCKED → 409
        mockMvc.perform(post("/api/users/{id}/lock", admin.getId()).header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/users/{id}/lock", locked.getId()).header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(status().isConflict());

        assertThat(all(AuditAction.USER_LOCKED)).isEmpty();
    }

    private List<AuditLog> all(AuditAction action) {
        return auditRepository.findAll().stream().filter(log -> log.getAction() == action).toList();
    }

    private AuditLog single(AuditAction action) {
        List<AuditLog> logs = all(action);
        assertThat(logs).as(action.name()).hasSize(1);
        return logs.getFirst();
    }
}
