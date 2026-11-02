package com.hrmworkforce.backend.modules.skill.controller;

import com.jayway.jsonpath.JsonPath;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.skill.dto.EmployeeSkillView;
import com.hrmworkforce.backend.modules.skill.dto.SkillRequirement;
import com.hrmworkforce.backend.modules.skill.event.EmployeeSkillDeclaredEvent;
import com.hrmworkforce.backend.modules.skill.service.SkillQueryService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Kỹ năng (3.9): danh mục, tự khai, xác nhận theo sơ đồ tổ chức, hàng chờ, tìm theo kỹ năng, SkillQueryService.
 * <p>
 * Công ty mẫu: phòng PTPM (trưởng phòng Chi) có team Backend (trưởng team Bình, thành viên An) và team QA (thành viên
 * Dũng, chưa có trưởng); phòng Kinh doanh (trưởng phòng Minh). Hà là HR.
 */
@Transactional
@RecordApplicationEvents
class SkillIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private OrgTestData org;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestEmployeeFactory employeeFactory;
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private SkillQueryService skillQueryService;
    @Autowired
    private ApplicationEvents events;
    @Autowired
    private EntityManager entityManager;

    private UUID hn;
    private UUID dn;
    private UUID chi;
    private UUID binh;
    private UUID an;
    private UUID dung;
    private UUID minh;
    private UUID ha;

    private String hrToken;
    private String chiToken;
    private String binhToken;
    private String anToken;
    private String dungToken;
    private String minhToken;

    private UUID java;
    private UUID spring;

    @BeforeEach
    void setUp() throws Exception {
        hn = org.office("HN");
        dn = org.office("DN");
        UUID ptpm = org.department("PTPM", false);
        UUID sales = org.department("SALES", false);
        UUID backend = org.team("BACKEND", ptpm);
        UUID qa = org.team("QA", ptpm);
        chi = org.employee("Chi", hn, ptpm, null);
        binh = org.employee("Binh", hn, ptpm, backend);
        an = org.employee("An", hn, ptpm, backend);
        dung = org.employee("Dung", dn, ptpm, qa);
        minh = org.employee("Minh", hn, sales, null);
        ha = org.employee("Ha", hn, ptpm, null);
        org.head(ptpm, chi);
        org.lead(backend, binh);
        org.head(sales, minh);

        hrToken = token("ha@skill.test", RoleCodes.HR, ha);
        chiToken = token("chi@skill.test", RoleCodes.MANAGER, chi);
        binhToken = token("binh@skill.test", RoleCodes.MANAGER, binh);
        anToken = token("an@skill.test", RoleCodes.EMPLOYEE, an);
        dungToken = token("dung@skill.test", RoleCodes.EMPLOYEE, dung);
        minhToken = token("minh@skill.test", RoleCodes.MANAGER, minh);

        java = createSkill("java", "Java", "PROGRAMMING_LANGUAGE");
        spring = createSkill("SPRING_BOOT", "Spring Boot", "FRAMEWORK");
    }

    // ===== Danh mục =====

    @Test
    void hrManagesTheCatalogAndEveryoneCanReadIt() throws Exception {
        send(post("/api/skills"), hrToken, skillJson("JAVA", "Kotlin", "PROGRAMMING_LANGUAGE"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SKILL_CODE_EXISTS"));
        send(post("/api/skills"), hrToken, skillJson("JAVA2", "JAVA", "PROGRAMMING_LANGUAGE"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SKILL_NAME_EXISTS"));
        send(post("/api/skills"), anToken, skillJson("REACT", "React", "FRAMEWORK"))
                .andExpect(status().isForbidden());
        send(post("/api/skills"), hrToken, skillJson("REACT", "React", "UNKNOWN"))
                .andExpect(status().isBadRequest());

        send(post("/api/skills/" + spring + "/deactivate"), hrToken, "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));

        mockMvc.perform(get("/api/skills").header(HttpHeaders.AUTHORIZATION, anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code", contains("JAVA")));
        mockMvc.perform(get("/api/skills?includeInactive=true&q=spring_b").header(HttpHeaders.AUTHORIZATION, anToken))
                .andExpect(jsonPath("$.data[*].code", contains("SPRING_BOOT")));
        mockMvc.perform(get("/api/skills?category=FRAMEWORK").header(HttpHeaders.AUTHORIZATION, anToken))
                .andExpect(jsonPath("$.data.length()").value(0));

        assertThat(audit().queryForObject(
                "select count(*) from audit_logs where action = 'SKILL_DEACTIVATED' and target_label = 'SPRING_BOOT'",
                Integer.class)).isEqualTo(1);
    }

    // ===== Tự khai và xác nhận =====

    @Test
    void declaringIsPendingUntilTheManagerConfirms() throws Exception {
        declare(anToken, java, "{\"level\": 4, \"yearsExperience\": 3, \"note\": \"Spring, JPA\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.selfLevel").value(4))
                .andExpect(jsonPath("$.data.level").value(4))
                .andExpect(jsonPath("$.data.confirmed").value(false));
        assertThat(events.stream(EmployeeSkillDeclaredEvent.class))
                .containsExactly(new EmployeeSkillDeclaredEvent(an, java, "JAVA", 4));

        // Bình (trưởng team của An) thấy trong hàng chờ, xác nhận
        mockMvc.perform(get("/api/employee-skills/pending").header(HttpHeaders.AUTHORIZATION, binhToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].employeeId").value(an.toString()))
                .andExpect(jsonPath("$.data.content[0].skill.skillCode").value("JAVA"));
        send(post("/api/employees/" + an + "/skills/" + java + "/confirm"), binhToken, "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.confirmedLevel").value(4))
                .andExpect(jsonPath("$.data.confirmed").value(true))
                .andExpect(jsonPath("$.data.confirmedByEmployeeId").value(binh.toString()));
        mockMvc.perform(get("/api/employee-skills/pending").header(HttpHeaders.AUTHORIZATION, binhToken))
                .andExpect(jsonPath("$.data.content.length()").value(0));

        // Sửa số năm / ghi chú: giữ xác nhận (3 và 3.0 là một)
        declare(anToken, java, "{\"level\": 4, \"yearsExperience\": 3.5, \"note\": \"Spring\"}")
                .andExpect(jsonPath("$.data.confirmed").value(true));
        // Đổi mức: xóa xác nhận, phát event lại
        declare(anToken, java, "{\"level\": 5, \"yearsExperience\": 3.5, \"note\": \"Spring\"}")
                .andExpect(jsonPath("$.data.confirmed").value(false))
                .andExpect(jsonPath("$.data.confirmedLevel").value(nullValue()))
                .andExpect(jsonPath("$.data.level").value(5));
        assertThat(events.stream(EmployeeSkillDeclaredEvent.class)).hasSize(2);

        assertThat(audit().queryForObject("""
                select count(*) from audit_logs
                where action = 'EMPLOYEE_SKILL_CONFIRMED' and target_id = ? and metadata->>'skill' = 'JAVA'
                """, Integer.class, an.toString())).isEqualTo(1);
    }

    @Test
    void managerCorrectionWinsAndMatchingItKeepsTheConfirmation() throws Exception {
        declare(anToken, java, "{\"level\": 4}");
        // Chi là trưởng phòng: cấp dưới hai tầng vẫn được sửa
        send(put("/api/employees/" + an + "/skills/" + java), chiToken, "{\"level\": 3}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.selfLevel").value(4))
                .andExpect(jsonPath("$.data.confirmedLevel").value(3))
                .andExpect(jsonPath("$.data.level").value(3));

        // An tự hạ xuống đúng mức đã chốt: giữ xác nhận
        declare(anToken, java, "{\"level\": 3}")
                .andExpect(jsonPath("$.data.confirmed").value(true))
                .andExpect(jsonPath("$.data.confirmedByEmployeeId").value(chi.toString()));
    }

    @Test
    void managerCanAddASkillTheEmployeeHasNotDeclared() throws Exception {
        send(put("/api/employees/" + an + "/skills/" + spring), binhToken, "{\"level\": 2}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.selfLevel").value(nullValue()))
                .andExpect(jsonPath("$.data.level").value(2))
                .andExpect(jsonPath("$.data.confirmed").value(true));
        send(post("/api/employees/" + an + "/skills/" + spring + "/confirm"), binhToken, "")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SKILL_NOT_SELF_DECLARED"));
    }

    @Test
    void verificationFollowsTheOrgChart() throws Exception {
        declare(anToken, java, "{\"level\": 4}");
        declare(binhToken, java, "{\"level\": 5}");

        // Minh quản lý phòng khác
        send(post("/api/employees/" + an + "/skills/" + java + "/confirm"), minhToken, "")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SKILL_VERIFY_OUT_OF_SCOPE"));
        // Không tự xác nhận
        send(post("/api/employees/" + binh + "/skills/" + java + "/confirm"), binhToken, "")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("SKILL_VERIFY_SELF"));
        // Nhân viên không có skill:verify
        send(post("/api/employees/" + binh + "/skills/" + java + "/confirm"), anToken, "")
                .andExpect(status().isForbidden());
        // Cấp trên của Bình là Chi
        send(post("/api/employees/" + binh + "/skills/" + java + "/confirm"), chiToken, "")
                .andExpect(status().isOk());
        // HR: dự phòng cho mọi người
        send(post("/api/employees/" + an + "/skills/" + java + "/confirm"), hrToken, "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.confirmedByEmployeeId").value(ha.toString()));

        // Hàng chờ của Chi: chỉ cấp dưới, không gồm mình
        declare(chiToken, spring, "{\"level\": 2}");
        declare(dungToken, java, "{\"level\": 2}");
        mockMvc.perform(get("/api/employee-skills/pending").header(HttpHeaders.AUTHORIZATION, chiToken))
                .andExpect(jsonPath("$.data.content[*].employeeId", contains(dung.toString())));
        mockMvc.perform(get("/api/employee-skills/pending").header(HttpHeaders.AUTHORIZATION, minhToken))
                .andExpect(jsonPath("$.data.content.length()").value(0));
    }

    @Test
    void terminatedEmployeesCannotBeVerified() throws Exception {
        declare(anToken, java, "{\"level\": 4}");
        org.status(an, EmployeeStatus.TERMINATED);
        send(post("/api/employees/" + an + "/skills/" + java + "/confirm"), hrToken, "")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_NOT_WORKING"));
    }

    @Test
    void inactiveSkillsCannotBeDeclaredButExistingOnesStay() throws Exception {
        declare(anToken, spring, "{\"level\": 2}");
        send(post("/api/skills/" + spring + "/deactivate"), hrToken, "").andExpect(status().isOk());

        declare(dungToken, spring, "{\"level\": 2}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("SKILL_INACTIVE"));
        declare(anToken, spring, "{\"level\": 3}").andExpect(status().isOk());
        mockMvc.perform(get("/api/employees/me/skills").header(HttpHeaders.AUTHORIZATION, anToken))
                .andExpect(jsonPath("$.data[0].skillCode").value("SPRING_BOOT"))
                .andExpect(jsonPath("$.data[0].skillActive").value(false));

        mockMvc.perform(delete("/api/employees/me/skills/" + spring).header(HttpHeaders.AUTHORIZATION, anToken))
                .andExpect(status().isNoContent());
        mockMvc.perform(delete("/api/employees/me/skills/" + spring).header(HttpHeaders.AUTHORIZATION, anToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_SKILL_NOT_FOUND"));
    }

    @Test
    void declaringRequiresAnEmployeeProfileAndAValidLevel() throws Exception {
        String noProfile = tokens.bearer(users.create("admin@skill.test", UserStatus.ACTIVE, RoleCodes.ADMIN));
        declare(noProfile, java, "{\"level\": 3}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_PROFILE_REQUIRED"));
        declare(anToken, java, "{\"level\": 6}").andExpect(status().isBadRequest());
        declare(anToken, java, "{\"level\": 3, \"yearsExperience\": 2.25}").andExpect(status().isBadRequest());
        declare(anToken, UUID.randomUUID(), "{\"level\": 3}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("SKILL_NOT_FOUND"));
    }

    @Test
    void onlySelfAndSkillReadersSeeAnEmployeesSkills() throws Exception {
        declare(anToken, java, "{\"level\": 4}");
        mockMvc.perform(get("/api/employees/" + an + "/skills").header(HttpHeaders.AUTHORIZATION, anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
        mockMvc.perform(get("/api/employees/" + an + "/skills").header(HttpHeaders.AUTHORIZATION, minhToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/employees/" + an + "/skills").header(HttpHeaders.AUTHORIZATION, dungToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/employees/" + UUID.randomUUID() + "/skills")
                        .header(HttpHeaders.AUTHORIZATION, hrToken))
                .andExpect(status().isNotFound());
    }

    // ===== Tìm theo kỹ năng =====

    @Test
    void searchRequiresEverySkillAtTheMinimumLevel() throws Exception {
        declare(anToken, java, "{\"level\": 4}");
        declare(anToken, spring, "{\"level\": 2}");
        declare(dungToken, java, "{\"level\": 3}");
        declare(binhToken, java, "{\"level\": 2}");
        send(post("/api/employees/" + an + "/skills/" + java + "/confirm"), binhToken, "");

        search(hrToken, "require=JAVA:3")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.content[*].fullName", contains("An", "Dung")));
        search(hrToken, "require=java:3&require=SPRING_BOOT:2")
                .andExpect(jsonPath("$.data.content[*].fullName", contains("An")))
                .andExpect(jsonPath("$.data.content[0].matchedSkills[*].skillCode", contains("JAVA", "SPRING_BOOT")));
        search(minhToken, "require=JAVA:3&confirmedOnly=true")
                .andExpect(jsonPath("$.data.content[*].fullName", contains("An")));
        search(hrToken, "require=JAVA&officeId=" + dn)
                .andExpect(jsonPath("$.data.content[*].fullName", contains("Dung")));
        search(hrToken, "require=JAVA&size=1&page=1")
                .andExpect(jsonPath("$.data.totalElements").value(3))
                .andExpect(jsonPath("$.data.content[*].fullName", contains("Binh")));

        org.status(dung, EmployeeStatus.TERMINATED);
        search(hrToken, "require=JAVA:3")
                .andExpect(jsonPath("$.data.content[*].fullName", contains("An")));
    }

    @Test
    void searchValidatesRequirementsAndPermission() throws Exception {
        search(anToken, "require=JAVA").andExpect(status().isForbidden());
        search(hrToken, "require=PYTHON")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        search(hrToken, "require=JAVA:9").andExpect(status().isBadRequest());
        search(hrToken, "require=JAVA&require=java:2").andExpect(status().isBadRequest());
    }

    // ===== SkillQueryService (cho AI-3, 3.4) =====

    @Test
    void queryServiceReturnsEffectiveLevelsAndWorkingMatches() throws Exception {
        declare(anToken, java, "{\"level\": 4}");
        send(put("/api/employees/" + an + "/skills/" + java), binhToken, "{\"level\": 3}");
        declare(dungToken, java, "{\"level\": 5}");

        assertThat(skillQueryService.skillsOf(an))
                .extracting(EmployeeSkillView::skillCode, EmployeeSkillView::level, EmployeeSkillView::confirmed)
                .containsExactly(tuple("JAVA", 3, true));
        assertThat(skillQueryService.skillsOf(List.of(an, dung, minh))).containsOnlyKeys(an, dung);
        assertThat(skillQueryService.employeesMatching(List.of(new SkillRequirement(java, 4)), false))
                .containsExactly(dung);
        assertThat(skillQueryService.employeesMatching(List.of(new SkillRequirement(java, 3)), true))
                .containsExactly(an);
        assertThat(skillQueryService.employeesMatching(List.of(), false)).isEmpty();
        assertThat(skillQueryService.skillExists(java)).isTrue();
        assertThat(skillQueryService.skillExists(UUID.randomUUID())).isFalse();
    }

    // ===== Hỗ trợ =====

    /** Audit ghi bằng record() trong transaction của test: flush trước khi đọc bằng JDBC. */
    private JdbcTemplate audit() {
        entityManager.flush();
        return jdbcTemplate;
    }

    private String token(String email, String role, UUID employeeId) {
        var user = users.create(email, UserStatus.ACTIVE, role);
        return tokens.bearer(employeeFactory.link(user, employeeRepository.findById(employeeId).orElseThrow()));
    }

    private UUID createSkill(String code, String name, String category) throws Exception {
        String body = send(post("/api/skills"), hrToken, skillJson(code, name, category))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.data.id"));
    }

    private ResultActions declare(String token, UUID skillId, String json) throws Exception {
        return send(put("/api/employees/me/skills/" + skillId), token, json);
    }

    private ResultActions search(String token, String query) throws Exception {
        return mockMvc.perform(get("/api/employee-skills/search?" + query).header(HttpHeaders.AUTHORIZATION, token));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, String json) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, token)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String skillJson(String code, String name, String category) {
        return "{\"code\": \"" + code + "\", \"name\": \"" + name + "\", \"category\": \"" + category + "\"}";
    }
}
