package com.hrmworkforce.backend.modules.user.controller;

import com.hrmworkforce.backend.modules.auth.entity.UserSession;
import com.hrmworkforce.backend.modules.auth.enums.SessionRevokeReason;
import com.hrmworkforce.backend.modules.auth.repository.UserSessionRepository;
import com.hrmworkforce.backend.common.security.DataScope;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.Role;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.repository.PermissionRepository;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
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

import java.util.HashSet;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class UserAdminControllerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private UserSessionRepository sessionRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private PermissionRepository permissionRepository;
    @Autowired
    private RolePermissionService rolePermissionService;

    @AfterEach
    void clearPermissionCache() {
        rolePermissionService.evictAll();
    }

    private User admin;
    private User hr;
    private User employee;

    @BeforeEach
    void setUp() {
        admin = users.create("ua.admin@test.com", UserStatus.ACTIVE, RoleCodes.ADMIN);
        hr = users.createCompanyHr("ua.hr@test.com");
        employee = users.create("ua.employee@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
    }

    // ===== Danh sách / chi tiết =====

    @Test
    void searchFiltersByKeywordStatusAndRole() throws Exception {
        users.create("ua.locked@test.com", UserStatus.LOCKED, RoleCodes.EMPLOYEE);

        mockMvc.perform(get("/api/users").param("keyword", "UA.").param("size", "100")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content", hasSize(4)))
                .andExpect(jsonPath("$.data.totalElements").value(4));

        mockMvc.perform(get("/api/users").param("keyword", "ua.").param("status", "LOCKED")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(jsonPath("$.data.content[*].email", containsInAnyOrder("ua.locked@test.com")));

        mockMvc.perform(get("/api/users").param("keyword", "ua.").param("role", "HR")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(jsonPath("$.data.content[*].email", containsInAnyOrder("ua.hr@test.com")));
    }

    @Test
    void searchSupportsPagination() throws Exception {
        mockMvc.perform(get("/api/users").param("keyword", "ua.").param("size", "2").param("page", "1")
                        .param("sort", "email,asc")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content", hasSize(1)))
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.size").value(2))
                .andExpect(jsonPath("$.data.totalPages").value(2));
    }

    @Test
    void invalidSortOrFilterReturns400() throws Exception {
        mockMvc.perform(get("/api/users").param("sort", "notAField")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SORT_PROPERTY"));
        mockMvc.perform(get("/api/users").param("sort", "[\"string\"]")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_SORT_PROPERTY"));
        mockMvc.perform(get("/api/users").param("status", "WHATEVER")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void employeeCannotListUsers() throws Exception {
        mockMvc.perform(get("/api/users").header(HttpHeaders.AUTHORIZATION, tokens.bearer(employee)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void getDetailAndUpdateProfile() throws Exception {
        mockMvc.perform(get("/api/users/{id}", employee.getId()).header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value("ua.employee@test.com"))
                .andExpect(jsonPath("$.data.roles[0]").value("EMPLOYEE"));

        mockMvc.perform(patch("/api/users/{id}", employee.getId())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\": \"  Nguyễn Văn A  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("Nguyễn Văn A"));
    }

    @Test
    void unknownUserReturns404AndInvalidIdReturns400() throws Exception {
        mockMvc.perform(get("/api/users/{id}", "01a13056-3346-7393-81cc-000000000000")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/users/not-a-uuid").header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(status().isBadRequest());
    }

    // ===== Khóa / mở khóa / vô hiệu hóa =====

    @Test
    void lockRevokesSessionsAndBlocksLoginUntilUnlocked() throws Exception {
        login("ua.employee@test.com").andExpect(status().isOk());

        action("lock", employee, hr)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("LOCKED"));

        List<UserSession> sessions = sessionRepository.findByUserId(employee.getId());
        assertThat(sessions).isNotEmpty()
                .allSatisfy(s -> assertThat(s.getRevokedReason()).isEqualTo(SessionRevokeReason.ACCOUNT_INACTIVE));
        login("ua.employee@test.com")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));

        action("unlock", employee, hr).andExpect(jsonPath("$.data.status").value("ACTIVE"));
        login("ua.employee@test.com").andExpect(status().isOk());
    }

    @Test
    void disableAndEnableAccount() throws Exception {
        action("disable", employee, hr).andExpect(jsonPath("$.data.status").value("DISABLED"));

        action("enable", employee, hr)
                .andExpect(status().isForbidden());
        action("enable", employee, admin)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
    }

    @Test
    void invalidStatusTransitionReturns409() throws Exception {
        action("unlock", employee, hr)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
        action("enable", employee, admin)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
    }

    @Test
    void cannotLockOrDisableSelf() throws Exception {
        action("lock", admin, admin)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANNOT_MODIFY_SELF"));
        action("disable", hr, hr)
                .andExpect(jsonPath("$.code").value("CANNOT_MODIFY_SELF"));
    }

    @Test
    void hrCannotManageAdminAccounts() throws Exception {
        action("lock", admin, hr)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADMIN_ACCOUNT_PROTECTED"));
        mockMvc.perform(patch("/api/users/{id}", admin.getId())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"displayName\": \"Hacked\"}"))
                .andExpect(jsonPath("$.code").value("ADMIN_ACCOUNT_PROTECTED"));
    }

    @Test
    void adminCanLockAnotherAdmin() throws Exception {
        User otherAdmin = users.create("ua.admin2@test.com", UserStatus.ACTIVE, RoleCodes.ADMIN);
        action("lock", otherAdmin, admin).andExpect(status().isOk());
    }

    // ===== Gán role =====

    @Test
    void assignRolesReplacesAllRoles() throws Exception {
        assignRoles(employee, admin, "[\"HR\", \"MANAGER\"]")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roles", containsInAnyOrder("HR", "MANAGER")));
    }

    @Test
    void assignRolesValidation() throws Exception {
        assignRoles(employee, admin, "[]")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        assignRoles(employee, admin, "[\"EMPLOYEE\", \"NOPE\"]")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROLE_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("Role does not exist: NOPE"));
    }

    @Test
    void adminCannotChangeOwnRoles() throws Exception {
        assignRoles(admin, admin, "[\"EMPLOYEE\"]")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CANNOT_MODIFY_SELF"));
    }

    @Test
    void hrWithoutRoleAssignPermissionGets403() throws Exception {
        assignRoles(employee, hr, "[\"MANAGER\"]")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void nonAdminWithRoleAssignCannotTouchAdminRole() throws Exception {
        // Role tùy chỉnh có role:assign nhưng không phải ADMIN
        Role delegateRole = new Role();
        delegateRole.setCode("UA_DELEGATE");
        delegateRole.setName("Delegate");
        delegateRole.setDataScope(DataScope.ALL); // mặc định SELF: không thao tác được tài khoản nào (1.4)
        delegateRole.setPermissions(new HashSet<>(
                permissionRepository.findAllByCodeIn(List.of(PermissionCodes.ROLE_ASSIGN))));
        roleRepository.saveAndFlush(delegateRole);
        User delegate = users.create("ua.delegate@test.com", UserStatus.ACTIVE, "UA_DELEGATE");

        assignRoles(employee, delegate, "[\"ADMIN\"]")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADMIN_ACCOUNT_PROTECTED"));
        assignRoles(admin, delegate, "[\"EMPLOYEE\"]")
                .andExpect(jsonPath("$.code").value("ADMIN_ACCOUNT_PROTECTED"));
        assignRoles(employee, delegate, "[\"MANAGER\"]")
                .andExpect(status().isOk());
    }

    private ResultActions action(String action, User target, User actor) throws Exception {
        return mockMvc.perform(post("/api/users/{id}/" + action, target.getId())
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor)));
    }

    private ResultActions assignRoles(User target, User actor, String rolesJson) throws Exception {
        return mockMvc.perform(put("/api/users/{id}/roles", target.getId())
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"roleCodes\": " + rolesJson + "}"));
    }

    private ResultActions login(String email) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\": \"%s\", \"password\": \"%s\"}".formatted(email, TestUserFactory.DEFAULT_PASSWORD)));
    }
}
