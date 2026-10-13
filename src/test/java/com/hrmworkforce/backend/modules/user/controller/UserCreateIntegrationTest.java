package com.hrmworkforce.backend.modules.user.controller;

import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractActivationFlowTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class UserCreateIntegrationTest extends AbstractActivationFlowTest {

    private User admin;
    private User hr;
    private User employee;

    @BeforeEach
    void setUp() {
        admin = users.create("p5.admin@test.com", UserStatus.ACTIVE, RoleCodes.ADMIN);
        hr = users.create("p5.hr@test.com", UserStatus.ACTIVE, RoleCodes.HR);
        employee = users.create("p5.emp@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
    }

    @Test
    void hrCreatesPendingEmployeeAndActivationMailIsSent() throws Exception {
        createUser(tokens.bearer(hr), "{\"email\":\"P5.New@Test.com\",\"displayName\":\"  New Hire  \"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.email").value("p5.new@test.com"))
                .andExpect(jsonPath("$.data.displayName").value("New Hire"))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.roles", contains("EMPLOYEE")));

        assertThat(awaitOtp("p5.new@test.com")).matches("\\d{6}");
        String createdBy = jdbcTemplate.queryForObject(
                "select created_by::text from users where email = 'p5.new@test.com'", String.class);
        assertThat(createdBy).isEqualTo(hr.getId().toString());
    }

    @Test
    void duplicateEmailIgnoringCaseIsRejected() throws Exception {
        createUser(tokens.bearer(hr), "{\"email\":\"p5.dup@test.com\",\"displayName\":\"Dup\"}")
                .andExpect(status().isCreated());

        createUser(tokens.bearer(hr), "{\"email\":\"P5.DUP@test.com\",\"displayName\":\"Dup 2\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_EXISTS"));
    }

    @Test
    void hrCannotAssignNonDefaultRoles() throws Exception {
        createUser(tokens.bearer(hr),
                "{\"email\":\"p5.mgr@test.com\",\"displayName\":\"Mgr\",\"roleCodes\":[\"MANAGER\"]}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void hrCanExplicitlyRequestEmployeeRole() throws Exception {
        createUser(tokens.bearer(hr),
                "{\"email\":\"p5.emp2@test.com\",\"displayName\":\"Emp\",\"roleCodes\":[\"EMPLOYEE\"]}")
                .andExpect(status().isCreated());
    }

    @Test
    void adminCanAssignRolesAtCreation() throws Exception {
        createUser(tokens.bearer(admin),
                "{\"email\":\"p5.lead@test.com\",\"displayName\":\"Lead\",\"roleCodes\":[\"MANAGER\",\"EMPLOYEE\"]}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.roles", containsInAnyOrder("MANAGER", "EMPLOYEE")));
    }

    @Test
    void unknownRoleIsRejected() throws Exception {
        createUser(tokens.bearer(admin),
                "{\"email\":\"p5.x@test.com\",\"displayName\":\"X\",\"roleCodes\":[\"NOPE\"]}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("ROLE_NOT_FOUND"));
    }

    @Test
    void employeeCannotCreateAccounts() throws Exception {
        createUser(tokens.bearer(employee), "{\"email\":\"p5.y@test.com\",\"displayName\":\"Y\"}")
                .andExpect(status().isForbidden());
    }

    @Test
    void invalidBodyIsRejected() throws Exception {
        createUser(tokens.bearer(hr), "{\"email\":\"not-an-email\",\"displayName\":\"\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }
}
