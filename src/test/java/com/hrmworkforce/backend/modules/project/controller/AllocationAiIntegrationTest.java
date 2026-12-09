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
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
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
    private UUID lan;
    private UUID an;
    private UUID dung;
    private LocalDate today;

    @BeforeEach
    void setUp() throws Exception {
        chat.reset();
        embeddings.reset();
        today = LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
        UUID hn = org.office("AIHN");
        UUID dev = org.department("AIDEV", false);
        UUID chi = org.employee("Chi", hn, dev, null);
        lan = org.employee("Lan", hn, dev, null);
        an = org.employee("An", hn, dev, null);
        UUID viet = org.employee("Viet", hn, dev, null);
        dung = org.employee("Dung", hn, dev, null);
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

    // ===== Phần B: trợ lý hỏi bằng câu (LLM giả trả JSON điều kiện; người, tải, lý do do lõi tính)

    @Test
    void b1_findPeopleForAnExistingTaskByItsKey() throws Exception {
        employeeSkill(an, react, 3);
        LocalDate monday = nextMonday();
        String key = taskKey(lanToken, "Màn hình React", 960, monday, monday.plusDays(4), react, 3);
        chat.respondWith(prompt -> "{\"intent\": \"FIND_PEOPLE\", \"taskKey\": \"%s\"}".formatted(key.toLowerCase()));

        ask(lanToken, "Ai làm được " + key + "?").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kind").value("PEOPLE"))
                .andExpect(jsonPath("$.data.understood.intent").value("FIND_PEOPLE"))
                .andExpect(jsonPath("$.data.understood.task.key").value(key))
                .andExpect(jsonPath("$.data.understood.virtualWork").value(false))
                .andExpect(jsonPath("$.data.people.from").value(monday.toString()))
                .andExpect(jsonPath("$.data.people.members[*].person.id", hasItem(an.toString())));

        // Câu hỏi + ngày + văn phòng được gửi đi; tên nhân viên thì không
        assertThat(chat.lastUserPrompt()).contains("Ai làm được " + key, "<offices>")
                .doesNotContain("Dung", "Viet");
    }

    @Test
    void b2_findPeopleForWorkNotCreatedYetAddsItToTheirLoad() throws Exception {
        LocalDate monday = nextMonday();
        employeeSkill(an, react, 3);
        employeeSkill(dung, react, 4);
        // An đã 36 giờ trong tuần đó: nhận thêm 10 giờ việc ảo thì vàng
        task(lanToken, "{\"title\": \"Việc cũ\", \"assigneeId\": \"%s\", \"estimateMinutes\": 2160, "
                .formatted(an) + "\"startDate\": \"%s\", \"dueDate\": \"%s\"}".formatted(monday, monday.plusDays(4)))
                .andExpect(status().isCreated());
        chat.respondWith(prompt -> """
                {"intent": "FIND_PEOPLE", "skills": [{"name": "reactjs", "minLevel": 3}, {"name": "Rust"}],
                 "hours": 10, "headcount": 2, "scope": "ALL", "from": "%s", "to": "%s"}"""
                .formatted(monday, monday.plusDays(4)));

        ask(lanToken, "Cần 2 người React mức 3 tuần sau, 10 giờ, ngoài dự án cũng được").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kind").value("PEOPLE"))
                .andExpect(jsonPath("$.data.understood.virtualWork").value(true))
                .andExpect(jsonPath("$.data.understood.skills[0].skillId").value(react.toString()))
                .andExpect(jsonPath("$.data.understood.skills[0].minLevel").value(3))
                .andExpect(jsonPath("$.data.understood.unmatchedSkills", contains("Rust")))
                .andExpect(jsonPath("$.data.understood.hours").value(10))
                .andExpect(jsonPath("$.data.understood.headcount").value(2))
                .andExpect(jsonPath("$.data.understood.from").value(monday.toString()))
                .andExpect(jsonPath("$.data.notes", hasItem("SKILL_NOT_IN_CATALOG")))
                .andExpect(jsonPath("$.data.people.members[*].person.id", contains(an.toString())))
                .andExpect(jsonPath("$.data.people.members[0].load.zone").value("YELLOW"))
                .andExpect(jsonPath("$.data.people.outside[*].person.id", contains(dung.toString())));
    }

    @Test
    void b3_onlyADescriptionTakesSkillsLikeTheTaskFormButWithoutLevels() throws Exception {
        employeeSkill(dung, react, 2);
        chat.respondWith(prompt -> prompt.contains("<task>")
                ? "{\"categoryId\": null, \"skills\": [{\"id\": \"%s\", \"minLevel\": 4}]}"
                .formatted(idOf(prompt, "s", "React"))
                : "{\"intent\": \"FIND_PEOPLE\", \"workDescription\": \"làm màn hình React\"}");

        ask(lanToken, "Tìm người làm màn hình React").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kind").value("PEOPLE"))
                .andExpect(jsonPath("$.data.notes", hasItem("SKILLS_FROM_DESCRIPTION")))
                .andExpect(jsonPath("$.data.understood.skills[*].skillId", contains(react.toString())))
                // Mức 4 của phần A bị bỏ: Dung mức 2 vẫn được gợi ý
                .andExpect(jsonPath("$.data.understood.skills[0].minLevel").value(nullValue()))
                .andExpect(jsonPath("$.data.people.outside[*].person.id", hasItem(dung.toString())));
        // Câu hỏi + chọn kỹ năng như nút "Gợi ý bằng AI"; cùng mô tả lần sau lấy từ bộ nhớ tạm
        assertThat(chat.calls()).isEqualTo(2);
        ask(lanToken, "Tìm người làm màn hình React").andExpect(status().isOk());
        assertThat(chat.calls()).isEqualTo(3);
    }

    @Test
    void b9_whenTheModelPicksNoSkillTheCategoryDefaultsAreUsed() throws Exception {
        UUID screen = jdbc.queryForObject("select id from work_categories where code = 'SCREEN'", UUID.class);
        jdbc.update("insert into work_category_skills (work_category_id, skill_id, min_level) values (?, ?, 3)",
                screen, typescript);
        employeeSkill(dung, typescript, 1);
        chat.respondWith(prompt -> prompt.contains("<task>")
                ? "{\"categoryId\": \"%s\", \"skills\": []}".formatted(idOf(prompt, "c", "Màn hình giao diện"))
                : "{\"intent\": \"FIND_PEOPLE\", \"workDescription\": \"màn hình báo cáo doanh thu\"}");

        ask(lanToken, "Cần người làm màn hình báo cáo doanh thu").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kind").value("PEOPLE"))
                .andExpect(jsonPath("$.data.notes", hasItem("SKILLS_FROM_DESCRIPTION")))
                .andExpect(jsonPath("$.data.understood.skills[*].skillId", contains(typescript.toString())))
                .andExpect(jsonPath("$.data.understood.skills[0].minLevel").value(nullValue()))
                .andExpect(jsonPath("$.data.people.outside[*].person.id", hasItem(dung.toString())));
    }

    @Test
    void b10_aRangeEntirelyInThePastFallsBackToTheDefaultFromToday() throws Exception {
        chat.respondWith(prompt -> """
                {"intent": "FIND_PEOPLE", "skills": [{"name": "React"}], "from": "%s", "to": "%s"}"""
                .formatted(today.minusDays(40), today.minusDays(30)));

        ask(lanToken, "Tìm người biết React từ tháng trước").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kind").value("PEOPLE"))
                .andExpect(jsonPath("$.data.notes", hasItem("RANGE_CLAMPED")))
                .andExpect(jsonPath("$.data.understood.from").value(today.toString()))
                .andExpect(jsonPath("$.data.understood.to").value(today.plusDays(13).toString()));
    }

    @Test
    void b11_aTaskKeyWithoutTheDashIsRepairedAndAnUnreadableOneIsNotReplacedByTheOpenTask() throws Exception {
        LocalDate monday = nextMonday();
        String key = taskKey(lanToken, "Màn hình React", 480, monday, monday.plusDays(1), react, 2);
        String openTask = taskId(lanToken, "Việc đang mở", 480, monday, monday.plusDays(1));

        chat.respondWith(prompt -> "{\"intent\": \"FIND_PEOPLE\", \"taskKey\": \"%s\"}".formatted(key.replace("-", "")));
        ask(lanToken, "Ai làm được " + key.replace("-", "") + "?", openTask).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kind").value("PEOPLE"))
                .andExpect(jsonPath("$.data.understood.task.key").value(key));

        chat.respondWith(prompt -> "{\"intent\": \"FIND_PEOPLE\", \"taskKey\": \"việc kia\"}");
        ask(lanToken, "Ai làm được việc kia?", openTask).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kind").value("CLARIFY"))
                .andExpect(jsonPath("$.data.understood.task").value(nullValue()))
                .andExpect(jsonPath("$.data.notes", hasItem("TASK_NOT_FOUND")));
    }

    @Test
    void b12_aSkillOutsideTheCatalogIsReportedNotGuessedFromTheDescription() throws Exception {
        chat.respondWith(prompt -> """
                {"intent": "FIND_PEOPLE", "skills": [{"name": "COBOL", "minLevel": 3}],
                 "workDescription": "viết chương trình COBOL", "office": "Huế"}""");

        ask(lanToken, "Tìm người biết COBOL mức 3 ở Huế").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kind").value("CLARIFY"))
                .andExpect(jsonPath("$.data.understood.unmatchedSkills", contains("COBOL")))
                .andExpect(jsonPath("$.data.understood.skills", hasSize(0)))
                .andExpect(jsonPath("$.data.notes", hasItem("SKILL_NOT_IN_CATALOG")))
                .andExpect(jsonPath("$.data.notes", hasItem("OFFICE_NOT_FOUND")));
        assertThat(chat.calls()).isEqualTo(1);
    }

    @Test
    void b4_teamAvailabilityShowsOnlyPeopleWorkingInTheProject() throws Exception {
        chat.respondWith(prompt -> "{\"intent\": \"TEAM_AVAILABILITY\"}");

        ask(lanToken, "Tuần sau ai còn rảnh?").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kind").value("TEAM"))
                .andExpect(jsonPath("$.data.understood.from")
                        .value(today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).toString()))
                .andExpect(jsonPath("$.data.team.total").value(2))
                .andExpect(jsonPath("$.data.team.people[*].person.id", containsInAnyOrder(lan.toString(), an.toString())));
    }

    @Test
    void b5_risksListAnUnassignedTaskStartingSoon() throws Exception {
        String key = taskKey(lanToken, "Báo cáo doanh thu", 480, today.plusDays(2), today.plusDays(3), null, 0);
        chat.respondWith(prompt -> "{\"intent\": \"PROJECT_RISK\"}");

        ask(lanToken, "Việc nào có nguy cơ trễ?").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kind").value("RISKS"))
                .andExpect(jsonPath("$.data.risks[0].key").value(key))
                .andExpect(jsonPath("$.data.risks[0].codes", contains("UNASSIGNED_STARTING")));
    }

    @Test
    void b6_unsupportedAndUnclearQuestionsGetNoData() throws Exception {
        chat.respondWith(prompt -> "{\"intent\": \"UNSUPPORTED\"}");
        ask(lanToken, "Lương của An bao nhiêu?").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kind").value("UNSUPPORTED"))
                .andExpect(jsonPath("$.data.people").value(nullValue()));

        chat.respondWith(prompt -> "{\"intent\": \"FIND_PEOPLE\", \"taskKey\": \"ZZZ-99\"}");
        ask(lanToken, "Ai làm được ZZZ-99?").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.kind").value("CLARIFY"))
                .andExpect(jsonPath("$.data.notes", hasItem("TASK_NOT_FOUND")));
    }

    @Test
    void b7_onlyCoordinatorsMayAskAndAFailingModelIs503() throws Exception {
        chat.respondWith(prompt -> "{\"intent\": \"PROJECT_RISK\"}");
        ask(anToken, "Việc nào có nguy cơ trễ?").andExpect(status().isForbidden());
        ask(vietToken, "Việc nào có nguy cơ trễ?").andExpect(status().isForbidden());
        ask(lanToken, " ").andExpect(status().isBadRequest());
        assertThat(chat.calls()).isZero();

        chat.failWith(new BusinessException(ErrorCode.AI_SERVICE_UNAVAILABLE));
        ask(lanToken, "Việc nào có nguy cơ trễ?").andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AI_SERVICE_UNAVAILABLE"));
        chat.reset();
        chat.respondWith(prompt -> "Không phải JSON");
        ask(lanToken, "Việc nào có nguy cơ trễ?").andExpect(status().isServiceUnavailable());
    }

    @Test
    void b8_theSuggestionListTakesExtraSkillsAndDatesFromTheAssistant() throws Exception {
        employeeSkill(dung, react, 4);
        LocalDate monday = nextMonday();
        String id = taskId(lanToken, "Việc chưa có kỹ năng", 480, monday, monday.plusDays(1));
        String url = "/api/tasks/" + id + "/assignee-suggestions";

        send(get(url), lanToken, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outsideNeedsSkills").value(true));
        send(get(url + "?skills=" + react + ":3&from=" + monday.plusDays(7) + "&to=" + monday.plusDays(9)), lanToken,
                null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.outsideNeedsSkills").value(false))
                .andExpect(jsonPath("$.data.from").value(monday.plusDays(7).toString()))
                .andExpect(jsonPath("$.data.to").value(monday.plusDays(9).toString()))
                .andExpect(jsonPath("$.data.outside[*].person.id", contains(dung.toString())));
        send(get(url + "?skills=react:3"), lanToken, null).andExpect(status().isBadRequest());
    }

    private ResultActions ask(String token, String question) throws Exception {
        return send(post("/api/projects/" + project + "/ai/assistant"), token,
                "{\"question\": \"%s\"}".formatted(question));
    }

    private ResultActions ask(String token, String question, String openTaskId) throws Exception {
        return send(post("/api/projects/" + project + "/ai/assistant"), token,
                "{\"question\": \"%s\", \"taskId\": \"%s\"}".formatted(question, openTaskId));
    }

    private ResultActions task(String token, String json) throws Exception {
        return send(post("/api/projects/" + project + "/tasks"), token, json);
    }

    private String taskKey(String token, String title, int minutes, LocalDate start, LocalDate due, UUID skill,
                           int level) throws Exception {
        String skills = skill == null ? "" : ", \"skills\": [{\"skillId\": \"%s\", \"minLevel\": %d}]".formatted(skill, level);
        String body = task(token, "{\"title\": \"%s\", \"estimateMinutes\": %d, \"startDate\": \"%s\", \"dueDate\": \"%s\"%s}"
                .formatted(title, minutes, start, due, skills)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.card.key");
    }

    private String taskId(String token, String title, int minutes, LocalDate start, LocalDate due) throws Exception {
        String body = task(token, "{\"title\": \"%s\", \"estimateMinutes\": %d, \"startDate\": \"%s\", \"dueDate\": \"%s\"}"
                .formatted(title, minutes, start, due)).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.card.id");
    }

    private void employeeSkill(UUID employee, UUID skill, int level) {
        jdbc.update("""
                insert into employee_skills (employee_id, skill_id, self_level, confirmed_level, confirmed_at)
                values (?, ?, ?, ?, now())
                """, employee, skill, level, level);
    }

    private LocalDate nextMonday() {
        return today.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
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
