package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.FakeAiConfiguration.FakeChatGateway;
import com.hrmworkforce.backend.support.FakeAiConfiguration.FakeEmbeddingGateway;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Trợ lý phân bổ AI, phần A (README module project mục 7.6): đoán nhóm công việc + kỹ năng từ chữ của việc.
 Công ty mẫu: Chi trưởng phòng, Lan PM, An thành viên, Viet quan sát, Dung ngoài dự án. LLM / embedding giả.
 */
@Transactional
class AllocationAiIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private OrgTestData org;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestEmployeeFactory employeeFactory;
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private ProjectMemberRepository memberRepository;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private FakeChatGateway chat;
    @Autowired
    private FakeEmbeddingGateway embeddings;
    @Autowired
    private Clock clock;

    private String lanToken;
    private String anToken;
    private String vietToken;
    private String dungToken;
    private UUID project;
    private UUID react;
    private UUID typescript;

    @BeforeEach
    void setUp() throws Exception {
        chat.reset();
        embeddings.reset();
        LocalDate today = LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
        UUID hn = org.office("AIHN");
        UUID dev = org.department("AIDEV", false);
        UUID chi = org.employee("Chi", hn, dev, null);
        UUID lan = org.employee("Lan", hn, dev, null);
        UUID an = org.employee("An", hn, dev, null);
        UUID viet = org.employee("Viet", hn, dev, null);
        UUID dung = org.employee("Dung", hn, dev, null);
        org.head(dev, chi);
        String chiToken = token("chi@ai.test", RoleCodes.MANAGER, chi);
        lanToken = token("lan@ai.test", RoleCodes.EMPLOYEE, lan);
        anToken = token("an@ai.test", RoleCodes.EMPLOYEE, an);
        vietToken = token("viet@ai.test", RoleCodes.EMPLOYEE, viet);
        dungToken = token("dung@ai.test", RoleCodes.EMPLOYEE, dung);
        project = UUID.fromString(JsonPath.read(send(post("/api/projects"), chiToken, """
                {"code": "AIP", "name": "AI", "type": "INTERNAL", "billable": false, "ownerDepartmentId": "%s",
                 "officeId": "%s", "pmEmployeeId": "%s", "pmAllocationPercent": 50, "startDate": "%s"}
                """.formatted(dev, hn, lan, today.minusDays(10))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString(), "$.data.id"));
        ProjectMember member = new ProjectMember();
        member.setProjectId(project);
        member.setEmployeeId(an);
        member.setRole(ProjectRole.MEMBER);
        member.setAllocationPercent(50);
        member.setFromDate(today.minusDays(10));
        memberRepository.saveAndFlush(member);
        send(post("/api/projects/" + project + "/observers"), lanToken, "{\"employeeId\": \"" + viet + "\"}")
                .andExpect(status().isCreated());
        react = skill("AIREACT", "React", "FRAMEWORK");
        typescript = skill("AITS", "TypeScript", "PROGRAMMING_LANGUAGE");
    }

    @AfterEach
    void tearDown() {
        chat.reset();
        embeddings.reset();
    }

    @Test
    void a1_thePmGetsACategoryAndSkillsChosenFromTheCatalog() throws Exception {
        UUID screen = jdbc.queryForObject("select id from work_categories where code = 'SCREEN'", UUID.class);
        chat.respondWith(prompt -> """
                {"categoryId": "%s", "skills": [{"id": "%s", "minLevel": 3}, {"id": "%s", "minLevel": 2},
                 {"id": "s99", "minLevel": 4}]}""".formatted(idOf(prompt, "c", "Màn hình giao diện"),
                idOf(prompt, "s", "React"), idOf(prompt, "s", "TypeScript")));

        profile(lanToken, "Màn hình đăng nhập React", "Form email, mật khẩu bằng TypeScript")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("AI"))
                .andExpect(jsonPath("$.data.category.id").value(screen.toString()))
                .andExpect(jsonPath("$.data.category.defaultMinutes").value(720))
                .andExpect(jsonPath("$.data.skills[*].skillId").value(contains(react.toString(), typescript.toString())))
                .andExpect(jsonPath("$.data.skills[*].minLevel").value(contains(3, 2)));

        // Gửi đi chữ của việc và danh mục, không có tên người trong dự án
        assertThat(chat.lastUserPrompt()).contains("Màn hình đăng nhập React", "React (framework)")
                .doesNotContain("Lan", "Chi ");
    }

    @Test
    void a2_membersMayAskButObserversAndOutsidersMayNot() throws Exception {
        chat.respondWith(prompt -> "{\"categoryId\": null, \"skills\": []}");

        profile(anToken, "Màn hình React", null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.category").value(nullValue()))
                .andExpect(jsonPath("$.data.skills", hasSize(0)));
        profile(vietToken, "Màn hình React", null).andExpect(status().isForbidden());
        profile(dungToken, "Màn hình React", null).andExpect(status().isForbidden());
        send(post("/api/projects/" + UUID.randomUUID() + "/ai/task-profile"), lanToken,
                "{\"title\": \"Màn hình React\"}").andExpect(status().isNotFound());
    }

    @Test
    void a3_whenTheModelIsDownTheSearchStillAnswers() throws Exception {
        chat.failWith(new BusinessException(ErrorCode.AI_SERVICE_UNAVAILABLE));

        profile(lanToken, "Sửa màn hình React bị lỗi", null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("SEARCH_ONLY"))
                .andExpect(jsonPath("$.data.skills[0].skillId").value(react.toString()))
                .andExpect(jsonPath("$.data.skills[0].minLevel").value(nullValue()));
    }

    @Test
    void a4_aBlankTitleIsRejectedAndTheStatusSaysTheAssistantIsOn() throws Exception {
        profile(lanToken, " ", "Mô tả").andExpect(status().isBadRequest());
        send(get("/api/allocation-assistant/status"), anToken, null)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true));
        mockMvc.perform(get("/api/allocation-assistant/status")).andExpect(status().isUnauthorized());
    }

    @Test
    void a5_askingTooOftenIsLimitedPerPersonWith429() throws Exception {
        chat.respondWith(prompt -> "{\"categoryId\": null, \"skills\": []}");
        // Mỗi lần một tiêu đề khác để không trúng bộ nhớ tạm (bộ nhớ tạm không tính vào giới hạn)
        for (int i = 0; i < 5; i++) {
            profile(lanToken, "Màn hình React số " + i, null).andExpect(status().isOk());
        }
        profile(lanToken, "Màn hình React số 6", null)
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
        profile(anToken, "Màn hình React số 7", null).andExpect(status().isOk());
    }

    private ResultActions profile(String token, String title, String description) throws Exception {
        String json = description == null ? "{\"title\": \"%s\"}".formatted(title)
                : "{\"title\": \"%s\", \"description\": \"%s\"}".formatted(title, description);
        return send(post("/api/projects/" + project + "/ai/task-profile"), token, json);
    }

    private UUID skill(String code, String name, String category) {
        return jdbc.queryForObject("insert into skills (code, name, category) values (?, ?, ?) returning id",
                UUID.class, code, name, category);
    }

    /** Mã ("c2", "s5") của mục có tên {@code name} trong prompt đã gửi. */
    private static String idOf(String prompt, String prefix, String name) {
        Matcher matcher = Pattern.compile("(" + prefix + "\\d+): " + Pattern.quote(name)).matcher(prompt);
        if (!matcher.find()) {
            throw new AssertionError(name + " not in prompt");
        }
        return matcher.group(1);
    }

    private String token(String email, String role, UUID employeeId) {
        var user = users.create(email, UserStatus.ACTIVE, role);
        return tokens.bearer(employeeFactory.link(user, employeeRepository.findById(employeeId).orElseThrow()));
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                               String token, String json) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, token);
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(request);
    }
}
