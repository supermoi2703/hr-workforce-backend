package com.hrmworkforce.backend.modules.user.controller;

import com.hrmworkforce.backend.common.security.DataScope;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.repository.AuditLogRepository;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class RoleControllerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private AuditLogRepository auditRepository;

    private User admin;
    private User hr;
    private User employee;

    @BeforeEach
    void setUp() {
        admin = users.create("role.admin@test.com", UserStatus.ACTIVE, RoleCodes.ADMIN);
        hr = users.create("role.hr@test.com", UserStatus.ACTIVE, RoleCodes.HR);
        employee = users.create("role.employee@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
    }

    /** Cache permission là singleton: test sửa role (rồi rollback) phải dọn cache để không ảnh hưởng test khác. */
    @AfterEach
    void clearPermissionCache() {
        rolePermissionService.evictAll();
    }

    @Test
    void listRolesWithPermissionsAndUserCount() throws Exception {
        mockMvc.perform(get("/api/roles").header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.code == 'ADMIN')].system", contains(true)))
                .andExpect(jsonPath("$.data[?(@.code == 'HR')].permissionCodes[*]",
                        hasItems("user:read", "user:lock", "role:read")))
                .andExpect(jsonPath("$.data[?(@.code == 'HR')].userCount", contains(
                        org.hamcrest.Matchers.greaterThanOrEqualTo(1))));
    }

    @Test
    void listPermissions() throws Exception {
        mockMvc.perform(get("/api/permissions").header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code", hasItems("user:read", "session:read-all")));
    }

    @Test
    void employeeCannotReadRoles() throws Exception {
        mockMvc.perform(get("/api/roles").header(HttpHeaders.AUTHORIZATION, tokens.bearer(employee)))
                .andExpect(status().isForbidden());
    }

    @Test
    void createCustomRole() throws Exception {
        createRole("ACCOUNTANT", "[\"user:read\"]")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.code").value("ACCOUNTANT"))
                .andExpect(jsonPath("$.data.system").value(false))
                .andExpect(jsonPath("$.data.dataScope").value("SELF")) // mặc định
                .andExpect(jsonPath("$.data.permissionCodes", contains("user:read")))
                .andExpect(jsonPath("$.data.userCount").value(0));

        createRole("ACCOUNTANT", "[]")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROLE_CODE_EXISTS"));
    }

    @Test
    void createRoleValidation() throws Exception {
        createRole("accountant", "[]")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        createRole("AUDITOR", "[\"user:read\", \"payroll:fly\"]")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PERMISSION_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Permission does not exist: payroll:fly"));
    }

    @Test
    void roleDataScopeCanBeSetAndChanged() throws Exception {
        mockMvc.perform(post("/api/roles")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"code": "TEAM_VIEWER", "name": "Team viewer", "permissionCodes": ["user:read"],
                                 "dataScope": "TEAM"}
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.dataScope").value("TEAM"));
        assertThat(rolePermissionService.getDataScope("TEAM_VIEWER")).isEqualTo(DataScope.TEAM);

        mockMvc.perform(put("/api/roles/{code}", "TEAM_VIEWER")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Team viewer", "permissionCodes": ["user:read"], "dataScope": "OFFICE"}
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dataScope").value("OFFICE"));
        assertThat(rolePermissionService.getDataScope("TEAM_VIEWER")).isEqualTo(DataScope.OFFICE); // cache đã xóa
        assertThat(auditRepository.findAll()).anySatisfy(log -> {
            assertThat(log.getAction()).isEqualTo(AuditAction.ROLE_UPDATED);
            assertThat(log.getMetadata()).contains("\"dataScopeFrom\"").contains("TEAM").contains("OFFICE");
        });

        // Không gửi dataScope → giữ nguyên
        updateRole("TEAM_VIEWER", "[\"user:read\"]").andExpect(jsonPath("$.data.dataScope").value("OFFICE"));
        mockMvc.perform(post("/api/roles")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\": \"BAD_SCOPE\", \"name\": \"X\", \"permissionCodes\": [], \"dataScope\": \"WORLD\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void hrCannotManageRoles() throws Exception {
        mockMvc.perform(post("/api/roles")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\": \"X_ROLE\", \"name\": \"X\", \"permissionCodes\": []}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void updatingSystemRolePermissionsTakesEffectImmediately() throws Exception {
        String hrToken = tokens.bearer(hr);
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, hrToken))
                .andExpect(jsonPath("$.data.permissions", hasItem("user:lock")));

        updateRole("HR", "[\"user:read\"]")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.permissionCodes", contains("user:read")));

        // Cùng access token cũ, permissions đã thay đổi ngay (tra từ cache đã được xóa)
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, hrToken))
                .andExpect(jsonPath("$.data.permissions", contains("user:read")))
                .andExpect(jsonPath("$.data.permissions", not(hasItem("user:lock"))));
        mockMvc.perform(post("/api/users/{id}/lock", employee.getId()).header(HttpHeaders.AUTHORIZATION, hrToken))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminRoleIsLocked() throws Exception {
        updateRole("ADMIN", "[\"user:read\"]")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SYSTEM_ROLE_PROTECTED"));
    }

    @Test
    void deleteRules() throws Exception {
        deleteRole("EMPLOYEE")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SYSTEM_ROLE_PROTECTED"));

        createRole("TEMP_ROLE", "[]").andExpect(status().isCreated());
        mockMvc.perform(put("/api/users/{id}/roles", employee.getId())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\": [\"EMPLOYEE\", \"TEMP_ROLE\"]}"))
                .andExpect(status().isOk());

        deleteRole("TEMP_ROLE")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ROLE_IN_USE"))
                .andExpect(jsonPath("$.message").value("Role is still assigned to 1 user(s)"));

        mockMvc.perform(put("/api/users/{id}/roles", employee.getId())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"roleCodes\": [\"EMPLOYEE\"]}"))
                .andExpect(status().isOk());
        deleteRole("TEMP_ROLE").andExpect(status().isOk());

        mockMvc.perform(get("/api/roles").header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(jsonPath("$.data[*].code", not(hasItem("TEMP_ROLE"))));
    }

    @Test
    void unknownRoleReturns404() throws Exception {
        mockMvc.perform(get("/api/roles/NOPE").header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(status().isNotFound());
    }

    @Test
    void getRoleByCode() throws Exception {
        mockMvc.perform(get("/api/roles/EMPLOYEE").header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("EMPLOYEE"))
                .andExpect(jsonPath("$.data.permissionCodes",
                        containsInAnyOrder("ai:policy-qa", "announcement:read", "attendance:punch", "attendance:read",
                                "project:read")));
    }

    private ResultActions createRole(String code, String permissionsJson) throws Exception {
        return mockMvc.perform(post("/api/roles")
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\": \"%s\", \"name\": \"%s\", \"permissionCodes\": %s}"
                        .formatted(code, code, permissionsJson)));
    }

    private ResultActions updateRole(String code, String permissionsJson) throws Exception {
        return mockMvc.perform(put("/api/roles/{code}", code)
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"name\": \"%s\", \"permissionCodes\": %s}".formatted(code, permissionsJson)));
    }

    private ResultActions deleteRole(String code) throws Exception {
        return mockMvc.perform(delete("/api/roles/{code}", code)
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)));
    }
}
