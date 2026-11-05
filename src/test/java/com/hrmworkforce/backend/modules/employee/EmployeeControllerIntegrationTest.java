package com.hrmworkforce.backend.modules.employee;

import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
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
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * API hồ sơ nhân viên (1.4): tạo / sửa / danh sách / chi tiết theo phạm vi dữ liệu, nhân viên tự sửa thông tin cá
 * nhân. Sơ đồ:
 * <pre>
 * Hà Nội: Phòng PTPM → Team Backend (trưởng team: Bình, MANAGER): An (EMPLOYEE). HR Hà (HR).
 * Đà Nẵng: Nga (EMPLOYEE, phòng khác). HR Tổng (HR + HR_COMPANY).
 * </pre>
 */
@Transactional
class EmployeeControllerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestEmployeeFactory employees;
    @Autowired
    private TestUserFactory users;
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

    private final UUID hanoi = UUID.randomUUID();
    private final UUID danang = UUID.randomUUID();
    private final UUID ptpm = UUID.randomUUID();
    private final UUID other = UUID.randomUUID();
    private final UUID backend = UUID.randomUUID();
    private final UUID position = UUID.randomUUID();
    private User ha;
    private User hrCompany;
    private User binh;
    private User an;
    private User nga;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        employees.ensureOrgUnits(hanoi, ptpm, backend, position);
        employees.ensureOrgUnits(danang, other, null, null);
        ha = people.member("emp.ha@test.com", RoleCodes.HR, ptpm, null, hanoi);
        binh = people.member("emp.binh@test.com", RoleCodes.MANAGER, ptpm, backend, hanoi);
        an = people.member("emp.an@test.com", RoleCodes.EMPLOYEE, ptpm, backend, hanoi);
        nga = people.member("emp.nga@test.com", RoleCodes.EMPLOYEE, other, null, danang);
        hrCompany = people.member("emp.hr-company@test.com", RoleCodes.HR, other, null, danang);
        hrCompany.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        userRepository.saveAndFlush(hrCompany);
        people.team(backend, "Backend", ptpm, binh);
    }

    @AfterEach
    void tearDown() {
        rolePermissionService.evictAll();
    }

    @Test
    void officeHrCreatesAProfileInTheirOffice() throws Exception {
        String id = JsonPath.read(create(ha, body("emp.new@test.com", hanoi, ptpm, backend))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.employeeCode").value(org.hamcrest.Matchers.matchesPattern("NV\\d{5,}")))
                .andExpect(jsonPath("$.data.status").value("ONBOARDING"))
                .andExpect(jsonPath("$.data.managerEmployeeId").value(binh.getEmployeeId().toString()))
                .andExpect(jsonPath("$.data.account").value(nullValue()))
                .andReturn().getResponse().getContentAsString(), "$.data.id");

        assertThat(auditCount("EMPLOYEE_CREATED", id)).isEqualTo(1);
    }

    @Test
    void officeHrCannotCreateInAnotherOfficeButCompanyHrCan() throws Exception {
        create(ha, body("emp.dn@test.com", danang, other, null))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_OUTSIDE_OFFICE"));
        create(hrCompany, body("emp.dn@test.com", danang, other, null)).andExpect(status().isCreated());
    }

    @Test
    void unitsMustExistAndTeamMustBelongToTheDepartment() throws Exception {
        create(hrCompany, body("emp.x@test.com", UUID.randomUUID(), ptpm, null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_ORG_UNIT_INVALID"));
        create(hrCompany, body("emp.x@test.com", hanoi, other, backend)) // Backend thuộc PTPM, không thuộc phòng khác
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("teamId")));
    }

    @Test
    void workEmailIsUnique() throws Exception {
        create(ha, body("EMP.AN@test.com", hanoi, ptpm, null))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_EXISTS"));
    }

    @Test
    void listFollowsTheDataScope() throws Exception {
        list(binh, "").andExpect(jsonPath("$.data.content[*].id").value(containsInAnyOrder(
                binh.getEmployeeId().toString(), an.getEmployeeId().toString())));
        list(ha, "").andExpect(jsonPath("$.data.content[*].id").value(not(hasItem(nga.getEmployeeId().toString()))))
                .andExpect(jsonPath("$.data.content[*].id").value(hasItem(an.getEmployeeId().toString())));
        list(hrCompany, "?officeId=" + danang).andExpect(jsonPath("$.data.content[*].id").value(containsInAnyOrder(
                nga.getEmployeeId().toString(), hrCompany.getEmployeeId().toString())));
        mockMvc.perform(get("/api/employees").header(HttpHeaders.AUTHORIZATION, tokens.bearer(an)))
                .andExpect(status().isForbidden());
    }

    @Test
    void listFiltersByTeamStatusAndKeyword() throws Exception {
        list(ha, "?teamId=" + backend + "&keyword=emp.an").andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.content[0].hasAccount").value(true))
                .andExpect(jsonPath("$.data.content[0].phone").doesNotExist());
        list(ha, "?status=ONBOARDING").andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void managerSeesTheTeamWithoutPersonalDetails() throws Exception {
        jdbcTemplate.update("update employees set phone = '0912345678' where id = ?", an.getEmployeeId());
        entityManager.clear(); // hồ sơ trong persistence context vẫn là bản cũ

        detail(binh, an).andExpect(status().isOk()).andExpect(jsonPath("$.data.personal").value(nullValue()));
        detail(ha, an).andExpect(jsonPath("$.data.personal.phone").value("0912345678"))
                .andExpect(jsonPath("$.data.account.status").value("ACTIVE"));
        detail(binh, nga).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("EMPLOYEE_NOT_FOUND"));
        detail(ha, nga).andExpect(status().isNotFound());
    }

    @Test
    void updateRecordsOneAuditWithTheChangedFields() throws Exception {
        // Giữ nguyên mọi trường như TestEmployeeFactory đã tạo, chỉ đổi level và điện thoại
        Map<String, Object> request = body("emp.an@test.com", hanoi, ptpm, backend);
        request.put("fullName", "Test emp.an@test.com");
        request.put("hireDate", "2026-01-05");
        request.put("positionId", jdbcTemplate.queryForObject("select position_id from employees where id = ?",
                UUID.class, an.getEmployeeId()));
        request.put("level", "SENIOR");
        request.put("personal", Map.of("phone", "0987654321"));
        request.put("version", version(an));

        update(ha, an, request).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.level").value("SENIOR"))
                .andExpect(jsonPath("$.data.personal.phone").value("0987654321"));

        entityManager.flush(); // audit chỉ save, chưa ghi xuống DB
        Map<String, Object> audit = jdbcTemplate.queryForMap("""
                select metadata::text as metadata from audit_logs where action = 'EMPLOYEE_UPDATED' and target_id = ?
                """, an.getEmployeeId().toString());
        assertThat((String) audit.get("metadata"))
                .contains("\"level\"", "\"before\": \"JUNIOR\"", "\"after\": \"SENIOR\"", "\"personalFields\"", "phone")
                .doesNotContain("0987654321") // thông tin cá nhân: chỉ tên trường
                .doesNotContain("fullName");  // chỉ các trường đổi
    }

    @Test
    void staleVersionIsRejected() throws Exception {
        Map<String, Object> request = body("emp.an@test.com", hanoi, ptpm, backend);
        request.put("version", version(an) + 5);

        update(ha, an, request).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_VERSION_CONFLICT"));
    }

    @Test
    void employeeReadsAndEditsTheirOwnPersonalDetails() throws Exception {
        mockMvc.perform(get("/api/employees/me").header(HttpHeaders.AUTHORIZATION, tokens.bearer(an)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(an.getEmployeeId().toString()))
                .andExpect(jsonPath("$.data.personal.phone").value(nullValue()));

        Map<String, Object> request = Map.of("personal", Map.of("phone", "+84912345678", "gender", "FEMALE",
                "address", "Hà Nội"), "version", version(an));
        mockMvc.perform(put("/api/employees/me").header(HttpHeaders.AUTHORIZATION, tokens.bearer(an))
                        .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.personal.phone").value("+84912345678"))
                .andExpect(jsonPath("$.data.level").value("JUNIOR"));
        assertThat(auditCount("EMPLOYEE_UPDATED", an.getEmployeeId().toString())).isEqualTo(1);
    }

    @Test
    void personalDetailsAreValidated() throws Exception {
        Map<String, Object> badPhone = Map.of("personal", Map.of("phone", "12345"), "version", version(an));
        putMe(an, badPhone).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        Map<String, Object> tooYoung = Map.of("personal", Map.of("dateOfBirth", java.time.LocalDate.now().minusYears(10)
                .toString()), "version", version(an));
        putMe(an, tooYoung).andExpect(status().isBadRequest());
    }

    @Test
    void detailCarriesTheManagerNameEvenWhenTheViewerCannotSeeTheManager() throws Exception {
        String binhName = jdbcTemplate.queryForObject("SELECT full_name FROM employees WHERE id = ?", String.class,
                binh.getEmployeeId());
        // An (EMPLOYEE) không có employee:read nhưng vẫn thấy tên quản lý trong hồ sơ của mình
        mockMvc.perform(get("/api/employees/me").header(HttpHeaders.AUTHORIZATION, tokens.bearer(an)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.manager.id").value(binh.getEmployeeId().toString()))
                .andExpect(jsonPath("$.data.manager.fullName").value(binhName));
        // Nga: phòng không có trưởng, không thuộc team → không có quản lý
        detail(hrCompany, nga).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.managerEmployeeId").value(nullValue()))
                .andExpect(jsonPath("$.data.manager").value(nullValue()));
    }

    @Test
    void accountWithoutProfileHasNoMe() throws Exception {
        User admin = users.create("emp.admin@test.com", UserStatus.ACTIVE, RoleCodes.ADMIN);
        mockMvc.perform(get("/api/employees/me").header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_PROFILE_REQUIRED"));
    }

    // ===== Tiện ích =====

    private Map<String, Object> body(String email, UUID office, UUID department, UUID team) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("fullName", "Nhân viên " + email);
        body.put("workEmail", email);
        body.put("officeId", office);
        body.put("departmentId", department);
        body.put("teamId", team);
        body.put("positionId", position);
        body.put("level", "JUNIOR");
        body.put("employmentType", "FULL_TIME");
        body.put("hireDate", "2026-11-10");
        return body;
    }

    private ResultActions create(User actor, Map<String, Object> body) throws Exception {
        return mockMvc.perform(post("/api/employees").header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor))
                .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body)));
    }

    private ResultActions update(User actor, User target, Map<String, Object> body) throws Exception {
        return mockMvc.perform(put("/api/employees/" + target.getEmployeeId())
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor))
                .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body)));
    }

    private ResultActions putMe(User actor, Map<String, Object> body) throws Exception {
        return mockMvc.perform(put("/api/employees/me").header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor))
                .contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body)));
    }

    private ResultActions list(User actor, String query) throws Exception {
        return mockMvc.perform(get("/api/employees" + query).header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor)))
                .andExpect(status().isOk());
    }

    private ResultActions detail(User actor, User target) throws Exception {
        return mockMvc.perform(get("/api/employees/" + target.getEmployeeId())
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor)));
    }

    private long version(User user) {
        return jdbcTemplate.queryForObject("select version from employees where id = ?", Long.class,
                user.getEmployeeId());
    }

    private int auditCount(String action, String targetId) {
        entityManager.flush();
        return jdbcTemplate.queryForObject("select count(*) from audit_logs where action = ? and target_id = ?",
                Integer.class, action, targetId);
    }
}
