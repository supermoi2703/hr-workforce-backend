package com.hrmworkforce.backend.modules.contract;

import com.hrmworkforce.backend.common.time.BusinessTime;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** API hợp đồng (1.5): tạo, luật ngày tháng, phạm vi dữ liệu, sửa / xóa / kết thúc sớm, hợp đồng của tôi, sắp hết hạn. */
@Transactional
class ContractControllerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private JsonMapper jsonMapper;
    @Autowired
    private EntityManager entityManager;

    private final LocalDate today = LocalDate.now(BusinessTime.ZONE);
    private User hr;
    private User otherOfficeHr;
    private User companyHr;
    private User manager;
    private User an;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        UUID hanoi = UUID.randomUUID();
        UUID danang = UUID.randomUUID();
        hr = people.person("ct.hr@test.com", RoleCodes.HR, hanoi);
        otherOfficeHr = people.person("ct.hr-dn@test.com", RoleCodes.HR, danang);
        companyHr = people.person("ct.hr-company@test.com", RoleCodes.HR, danang);
        companyHr.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        userRepository.saveAndFlush(companyHr);
        manager = people.person("ct.manager@test.com", RoleCodes.MANAGER, hanoi);
        an = people.person("ct.an@test.com", RoleCodes.EMPLOYEE, hanoi);
    }

    @AfterEach
    void tearDown() {
        rolePermissionService.evictAll();
    }

    @Test
    void createsAContractWithItsFirstSalary() throws Exception {
        create(hr, body(an, "HD-1", "FIXED_TERM", today.minusDays(10), today.plusDays(100)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.contract.state").value("ACTIVE"))
                .andExpect(jsonPath("$.data.contract.employeeCode").exists())
                .andExpect(jsonPath("$.data.salaries.length()").value(1))
                .andExpect(jsonPath("$.data.salaries[0].baseSalary").value(20000000))
                .andExpect(jsonPath("$.data.salaries[0].insuranceSalary").value(20000000)) // mặc định bằng lương cơ bản
                .andExpect(jsonPath("$.data.salaries[0].effectiveFrom").value(today.minusDays(10).toString()));
    }

    @Test
    void contractRulesAreEnforced() throws Exception {
        create(hr, body(an, "HD-1", "FIXED_TERM", today, today.plusDays(100))).andExpect(status().isCreated());

        create(hr, body(an, "HD-1", "FIXED_TERM", today.plusDays(200), today.plusDays(300)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONTRACT_NUMBER_EXISTS"));
        create(hr, body(an, "HD-2", "FIXED_TERM", today.plusDays(100), today.plusDays(300)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("CONTRACT_OVERLAP"));
        create(hr, body(an, "HD-3", "INDEFINITE", today.plusDays(200), today.plusDays(300)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CONTRACT_INVALID_DATES"));
        create(hr, body(an, "HD-4", "FIXED_TERM", today.plusDays(200), null))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CONTRACT_INVALID_DATES"));
        create(hr, body(an, "HD-5", "FIXED_TERM", LocalDate.of(2020, 1, 1), LocalDate.of(2020, 6, 1)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("CONTRACT_INVALID_DATES"));
    }

    @Test
    void terminatedEmployeeGetsNoNewContract() throws Exception {
        jdbcTemplate.update("update employees set status = 'TERMINATED', termination_date = ? where id = ?",
                today, an.getEmployeeId());
        entityManager.clear(); // hồ sơ trong persistence context vẫn là bản cũ

        create(hr, body(an, "HD-1", "FIXED_TERM", today, today.plusDays(100)))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("EMPLOYEE_TERMINATED"));
    }

    @Test
    void accessFollowsTheDataScope() throws Exception {
        String id = id(create(hr, body(an, "HD-1", "INDEFINITE", today, null)));

        detail(hr, id).andExpect(status().isOk());
        detail(otherOfficeHr, id).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("CONTRACT_NOT_FOUND"));
        detail(companyHr, id).andExpect(status().isOk());
        detail(manager, id).andExpect(status().isForbidden());
        detail(an, id).andExpect(status().isForbidden());

        create(otherOfficeHr, body(an, "HD-2", "INDEFINITE", today.plusDays(10), null))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("EMPLOYEE_NOT_FOUND"));

        list(hr, "").andExpect(jsonPath("$.data.content[*].id").value(hasItem(id)));
        list(otherOfficeHr, "").andExpect(jsonPath("$.data.content[*].id").value(not(hasItem(id))));
    }

    @Test
    void listHasNoSalaryAndFilters() throws Exception {
        create(hr, body(an, "HD-1", "INDEFINITE", today, null)).andExpect(status().isCreated());

        list(hr, "?state=ACTIVE&type=INDEFINITE&employeeId=" + an.getEmployeeId())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].baseSalary").doesNotExist())
                .andExpect(jsonPath("$.data.content[0].salaries").doesNotExist());
        list(hr, "?state=UPCOMING&employeeId=" + an.getEmployeeId())
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void listSearchesByContractNumberAndEmployee() throws Exception {
        create(hr, body(an, "HD-TIM_1", "INDEFINITE", today, null)).andExpect(status().isCreated());
        String code = jdbcTemplate.queryForObject("SELECT employee_code FROM employees WHERE id = ?", String.class,
                an.getEmployeeId());

        list(hr, "?keyword=hd-tim").andExpect(jsonPath("$.data.totalElements").value(1));
        list(hr, "?keyword=" + code).andExpect(jsonPath("$.data.totalElements").value(1));
        // _ là ký tự thường, không phải ký tự đại diện của LIKE
        list(hr, "?keyword=HD_TIM").andExpect(jsonPath("$.data.totalElements").value(0));
        list(hr, "?keyword=khong-co").andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void onlyUpcomingContractsCanBeChangedOrDeleted() throws Exception {
        String upcoming = id(create(hr, body(an, "HD-2", "FIXED_TERM", today.plusDays(30), today.plusDays(90))));
        Map<String, Object> change = body(an, "HD-2B", "FIXED_TERM", today.plusDays(40), today.plusDays(90));
        change.remove("employeeId");
        change.put("version", 0);

        put(hr, upcoming, change).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contract.contractNumber").value("HD-2B"))
                .andExpect(jsonPath("$.data.salaries[0].effectiveFrom").value(today.plusDays(40).toString()));
        entityManager.flush(); // audit chỉ save, chưa ghi xuống DB
        assertThat(jdbcTemplate.queryForObject("""
                select metadata::text from audit_logs where action = 'CONTRACT_UPDATED' and target_id = ?
                """, String.class, upcoming))
                .contains("\"contractNumber\"", "\"before\": \"HD-2\"", "\"after\": \"HD-2B\"", "\"startDate\"")
                .doesNotContain("\"type\"", "20000000"); // chỉ trường đổi, không có số tiền
        change.put("version", 0);
        put(hr, upcoming, change).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONTRACT_VERSION_CONFLICT"));
        mockMvc.perform(delete("/api/contracts/" + upcoming).header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isNoContent());

        String active = id(create(hr, body(an, "HD-1", "FIXED_TERM", today, today.plusDays(90))));
        change.put("version", version(active));
        put(hr, active, change).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONTRACT_NOT_EDITABLE"));
        mockMvc.perform(delete("/api/contracts/" + active).header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isConflict());
    }

    @Test
    void contractCanBeEndedEarly() throws Exception {
        String id = id(create(hr, body(an, "HD-1", "INDEFINITE", today.minusDays(30), null)));
        addSalary(id, today.plusDays(60)).andExpect(status().isCreated());

        end(id, today.plusDays(10), version(id)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.contract.endDate").value(today.plusDays(10).toString()))
                .andExpect(jsonPath("$.data.salaries.length()").value(1)); // mức sau ngày kết thúc bị xóa

        end(id, today.plusDays(20), version(id)).andExpect(status().isBadRequest()) // không kéo dài được
                .andExpect(jsonPath("$.code").value("CONTRACT_INVALID_DATES"));
    }

    @Test
    void employeeSeesTheirOwnContracts() throws Exception {
        create(hr, body(an, "HD-1", "INDEFINITE", today, null)).andExpect(status().isCreated());

        mockMvc.perform(get("/api/contracts/me").header(HttpHeaders.AUTHORIZATION, tokens.bearer(an)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].contract.contractNumber").value("HD-1"))
                .andExpect(jsonPath("$.data[0].salaries[0].baseSalary").value(20000000));
        mockMvc.perform(get("/api/contracts/me").header(HttpHeaders.AUTHORIZATION, tokens.bearer(manager)))
                .andExpect(jsonPath("$.data.length()").value(0));
    }

    @Test
    void expiringSkipsContractsWithAFollowUp() throws Exception {
        String ending = id(create(hr, body(an, "HD-1", "FIXED_TERM", today, today.plusDays(20))));
        User lan = people.person("ct.lan@test.com", RoleCodes.EMPLOYEE, jdbcTemplate.queryForObject(
                "select office_id from employees where id = ?", UUID.class, an.getEmployeeId()));
        String renewed = id(create(hr, body(lan, "HD-2", "FIXED_TERM", today, today.plusDays(20))));
        create(hr, body(lan, "HD-3", "INDEFINITE", today.plusDays(21), null)).andExpect(status().isCreated());

        mockMvc.perform(get("/api/contracts/expiring").header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id").value(hasItem(ending)))
                .andExpect(jsonPath("$.data[*].id").value(not(hasItem(renewed))));
        mockMvc.perform(get("/api/contracts/expiring").param("days", "10")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(jsonPath("$.data[*].id").value(not(hasItem(ending))));
    }

    // ===== Tiện ích =====

    private Map<String, Object> body(User employee, String number, String type, LocalDate start, LocalDate end) {
        Map<String, Object> body = new HashMap<>();
        body.put("employeeId", employee.getEmployeeId());
        body.put("contractNumber", number);
        body.put("type", type);
        body.put("startDate", start.toString());
        body.put("endDate", end == null ? null : end.toString());
        body.put("salary", Map.of("baseSalary", 20000000, "lunchAllowance", 1200000));
        return body;
    }

    private ResultActions create(User actor, Map<String, Object> body) throws Exception {
        return mockMvc.perform(post("/api/contracts").header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor))
                .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body)));
    }

    private ResultActions put(User actor, String id, Map<String, Object> body) throws Exception {
        return mockMvc.perform(MockMvcRequestBuilders.put("/api/contracts/" + id).header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor))
                .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body)));
    }

    private ResultActions end(String id, LocalDate endDate, long version) throws Exception {
        return mockMvc.perform(post("/api/contracts/" + id + "/end").header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr))
                .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(
                        Map.of("endDate", endDate.toString(), "reason", "Nghỉ sớm", "version", version))));
    }

    private ResultActions addSalary(String id, LocalDate effectiveFrom) throws Exception {
        return mockMvc.perform(post("/api/contracts/" + id + "/salaries")
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr))
                .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(Map.of(
                        "effectiveFrom", effectiveFrom.toString(), "amounts", Map.of("baseSalary", 25000000)))));
    }

    private ResultActions detail(User actor, String id) throws Exception {
        return mockMvc.perform(get("/api/contracts/" + id).header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor)));
    }

    private ResultActions list(User actor, String query) throws Exception {
        return mockMvc.perform(get("/api/contracts" + query).header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor)))
                .andExpect(status().isOk());
    }

    private static String id(ResultActions created) throws Exception {
        return JsonPath.read(created.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(),
                "$.data.contract.id");
    }

    private long version(String contractId) {
        return jdbcTemplate.queryForObject("select version from employment_contracts where id = ?", Long.class,
                UUID.fromString(contractId));
    }
}
