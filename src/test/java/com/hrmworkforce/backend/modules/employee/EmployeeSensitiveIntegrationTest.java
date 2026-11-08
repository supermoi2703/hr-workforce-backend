package com.hrmworkforce.backend.modules.employee;

import com.hrmworkforce.backend.modules.employee.service.EmployeeSensitiveQueryService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Thông tin nhạy cảm (1.4): chỉ HR (employee:sensitive, trong phạm vi) sửa và xem; nhân viên chỉ xem của mình; Manager
 * không xem. Audit không chứa giá trị.
 */
@Transactional
class EmployeeSensitiveIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private EmployeeSensitiveQueryService sensitiveQueryService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private JsonMapper jsonMapper;

    private final UUID hanoi = UUID.randomUUID();
    private final UUID ptpm = UUID.randomUUID();
    private final UUID backend = UUID.randomUUID();
    private User ha;
    private User binh;
    private User an;
    private User otherOfficeHr;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        ha = people.member("sen.ha@test.com", RoleCodes.HR, ptpm, null, hanoi);
        binh = people.member("sen.binh@test.com", RoleCodes.MANAGER, ptpm, backend, hanoi);
        an = people.member("sen.an@test.com", RoleCodes.EMPLOYEE, ptpm, backend, hanoi);
        otherOfficeHr = people.person("sen.hr-dn@test.com", RoleCodes.HR, UUID.randomUUID());
        people.team(backend, "Backend", ptpm, binh);
    }

    @AfterEach
    void tearDown() {
        rolePermissionService.evictAll();
    }

    @Test
    void hrSavesSensitiveDetailsAndAuditHasOnlyFieldNames() throws Exception {
        save(ha, an, sample(null)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nationalId").value("001099012345"))
                .andExpect(jsonPath("$.data.taxDependents").value(2))
                .andExpect(jsonPath("$.data.version").value(0));

        Map<String, Object> second = sample(0L);
        second.put("bankAccountNo", "9876543210");
        save(ha, an, second).andExpect(status().isOk()).andExpect(jsonPath("$.data.version").value(1));

        String audit = jdbcTemplate.queryForObject("""
                select string_agg(metadata::text, ' ') from audit_logs
                where action = 'EMPLOYEE_SENSITIVE_UPDATED' and target_id = ?
                """, String.class, an.getEmployeeId().toString());
        assertThat(audit).contains("nationalId", "bankAccountNo")
                .doesNotContain("001099012345", "9876543210", "8012345678");
        assertThat(sensitiveQueryService.taxDependentsOf(an.getEmployeeId())).isEqualTo(2);
        assertThat(sensitiveQueryService.taxDependentsOf(binh.getEmployeeId())).isZero(); // chưa khai
    }

    @Test
    void savingNothingLeavesNoRowAndNoHistory() throws Exception {
        Map<String, Object> empty = new HashMap<>();
        empty.put("taxDependents", 0);
        empty.put("version", null);

        save(ha, an, empty).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(nullValue()));

        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from audit_logs where action = 'EMPLOYEE_SENSITIVE_UPDATED' and target_id = ?
                """, Integer.class, an.getEmployeeId().toString())).isZero();
        assertThat(jdbcTemplate.queryForObject("select count(*) from employee_sensitive_info where employee_id = ?",
                Integer.class, an.getEmployeeId())).isZero();
    }

    @Test
    void employeeOnlyReadsTheirOwn() throws Exception {
        save(ha, an, sample(null)).andExpect(status().isOk());

        mockMvc.perform(get("/api/employees/me/sensitive").header(HttpHeaders.AUTHORIZATION, tokens.bearer(an)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.taxCode").value("8012345678"));
        save(an, an, sample(0L)).andExpect(status().isForbidden());
    }

    @Test
    void managerAndHrOfAnotherOfficeCannotSeeIt() throws Exception {
        mockMvc.perform(get("/api/employees/" + an.getEmployeeId() + "/sensitive")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(binh)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/employees/" + an.getEmployeeId() + "/sensitive")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(otherOfficeHr)))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/api/employees/" + an.getEmployeeId() + "/sensitive")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(ha)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.version").value(nullValue())); // chưa khai
    }

    @Test
    void formatsAreValidatedAndIdsAreUnique() throws Exception {
        Map<String, Object> bad = sample(null);
        bad.put("nationalId", "12345");
        save(ha, an, bad).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        save(ha, an, sample(null)).andExpect(status().isOk());
        save(ha, binh, sample(null)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_SENSITIVE_DUPLICATE"));
    }

    private static Map<String, Object> sample(Long version) {
        Map<String, Object> body = new HashMap<>();
        body.put("nationalId", "001099012345");
        body.put("nationalIdIssuedOn", "2021-04-10");
        body.put("nationalIdIssuedPlace", "Cục Cảnh sát QLHC về TTXH");
        body.put("taxCode", "8012345678");
        body.put("socialInsuranceNo", "0123456789");
        body.put("bankName", "Vietcombank");
        body.put("bankAccountNo", "0011001234567");
        body.put("bankAccountHolder", "NGUYEN VAN AN");
        body.put("taxDependents", 2);
        body.put("version", version);
        return body;
    }

    private ResultActions save(User actor, User target, Map<String, Object> body) throws Exception {
        return mockMvc.perform(put("/api/employees/" + target.getEmployeeId() + "/sensitive")
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor))
                .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body)));
    }
}
