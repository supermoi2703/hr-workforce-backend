package com.hrmworkforce.backend.modules.user.controller;

import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * /api/users theo phạm vi dữ liệu của user:read (1.4): HR văn phòng chỉ thấy và thao tác trên tài khoản gắn hồ sơ trong
 * văn phòng mình; tài khoản không có hồ sơ chỉ người có phạm vi ALL thấy. Ngoài phạm vi → 404.
 */
@Transactional
class UserScopeIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private RolePermissionService rolePermissionService;

    private User hanoiHr;
    private User hanoiEmployee;
    private User danangEmployee;
    private User noProfile;
    private User admin;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        UUID hanoi = UUID.randomUUID();
        hanoiHr = people.person("us.hr@test.com", RoleCodes.HR, hanoi);
        hanoiEmployee = people.person("us.an@test.com", RoleCodes.EMPLOYEE, hanoi);
        danangEmployee = people.person("us.nga@test.com", RoleCodes.EMPLOYEE, UUID.randomUUID());
        noProfile = users.create("us.tech@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        admin = users.create("us.admin@test.com", UserStatus.ACTIVE, RoleCodes.ADMIN);
    }

    @AfterEach
    void tearDown() {
        rolePermissionService.evictAll();
    }

    @Test
    void officeHrListsOnlyAccountsOfTheirOffice() throws Exception {
        mockMvc.perform(get("/api/users").param("keyword", "us.")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hanoiHr)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[*].email")
                        .value(containsInAnyOrder("us.hr@test.com", "us.an@test.com")));
        mockMvc.perform(get("/api/users").param("keyword", "us.").param("size", "50")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(jsonPath("$.data.content[*].email")
                        .value(hasItems("us.nga@test.com", "us.tech@test.com", "us.admin@test.com")));
    }

    @Test
    void accountsOutsideTheScopeLookMissing() throws Exception {
        mockMvc.perform(get("/api/users/" + hanoiEmployee.getId())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hanoiHr)))
                .andExpect(status().isOk());
        for (User outside : new User[]{danangEmployee, noProfile}) {
            mockMvc.perform(get("/api/users/" + outside.getId())
                            .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hanoiHr)))
                    .andExpect(status().isNotFound());
            mockMvc.perform(post("/api/users/" + outside.getId() + "/lock")
                            .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hanoiHr)))
                    .andExpect(status().isNotFound());
        }
        mockMvc.perform(post("/api/users/" + hanoiEmployee.getId() + "/lock")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hanoiHr)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("LOCKED"));
    }
}
