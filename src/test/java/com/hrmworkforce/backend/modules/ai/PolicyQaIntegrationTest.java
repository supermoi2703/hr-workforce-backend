package com.hrmworkforce.backend.modules.ai;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.ai.policyqa.PolicyParameterWhitelist;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.FakeAiConfiguration.FakeChatGateway;
import com.hrmworkforce.backend.support.FakeAiConfiguration.FakeEmbeddingGateway;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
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

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Trợ lý hỏi đáp chính sách (AI-2) với cổng LLM giả: quyền, luồng trả lời, giá trị tham số hiện hành theo văn phòng và
 * ngày, giới hạn tần suất, lỗi nhà cung cấp, và log không chứa câu hỏi.
 * Sơ đồ: HR Hà (HR, văn phòng Hà Nội), Admin (không hồ sơ nhân viên), An (nhân viên).
 */
@Transactional
class PolicyQaIntegrationTest extends AbstractIntegrationTest {

    private static final String API = "/api/ai/policy-qa";
    private static final String WFH_QUESTION =
            "WFH chủ động tối đa bao nhiêu ngày mỗi tuần mỗi tháng, giới hạn thế nào?";
    private static final String WEEKLY_KEY = "remote.max_personal_days_per_week";

    private final UUID hanoi = UUID.randomUUID();
    private final UUID ptpm = UUID.randomUUID();

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestEmployeeFactory employees;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private JsonMapper jsonMapper;
    @Autowired
    private PolicySettings policySettings;
    @Autowired
    private FakeChatGateway chat;
    @Autowired
    private FakeEmbeddingGateway embeddings;
    @Autowired
    private Clock clock;
    @Autowired
    private EntityManager entityManager;

    private User hr;
    private User admin;
    private User an;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        policySettings.evict();
        employees.ensureOrgUnits(hanoi, ptpm, null, null);
        hr = people.member("qa.hr@test.com", RoleCodes.HR, ptpm, null, hanoi);
        admin = people.person("qa.admin@test.com", RoleCodes.ADMIN, null);
        an = people.member("qa.an@test.com", RoleCodes.EMPLOYEE, ptpm, null, hanoi);
        chat.reset();
        embeddings.reset();
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
        policySettings.evict(); // cache có thể đã nạp giá trị test chèn, sẽ bị rollback
        chat.reset();
        embeddings.reset();
    }

    @Test
    void everyRoleCanAskButOnlyWhenSignedIn() throws Exception {
        ask(hr, WFH_QUESTION).andExpect(status().isOk());
        ask(admin, WFH_QUESTION).andExpect(status().isOk());
        ask(an, WFH_QUESTION).andExpect(status().isOk());
        send(get(API + "/status"), an).andExpect(status().isOk());
        mockMvc.perform(post(API).contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"x\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aQuestionGetsAnAnswerWithTheSourceDocument() throws Exception {
        ask(hr, WFH_QUESTION)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answered").value(true))
                .andExpect(jsonPath("$.data.answer").value("Fake answer"))
                .andExpect(jsonPath("$.data.sources[0].file").value("remote-work.md"))
                .andExpect(jsonPath("$.data.sources[0].excerpt").isNotEmpty());
    }

    @Test
    void aQuestionOutsideThePolicyIsRefusedAndTheModelIsNotCalled() throws Exception {
        ask(hr, "xyzzy quantum banana pudding")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answered").value(false))
                .andExpect(jsonPath("$.data.sources").isEmpty());

        assertThat(chat.calls()).isZero();
    }

    @Test
    void everyAllowedParameterKeyReallyExistsWithAValueInForce() {
        LocalDate today = LocalDate.now(clock);

        for (String key : PolicyParameterWhitelist.keys()) {
            assertThat(policySettings.findRaw(key, null, today)).as("khóa %s", key).isPresent();
        }
    }

    @Test
    void theCurrentValueSetByHrReachesTheModelNotTheDefaultInTheDocument() throws Exception {
        setPolicy(WEEKLY_KEY, null, "3", LocalDate.now(clock));

        ask(hr, WFH_QUESTION).andExpect(status().isOk());

        assertThat(chat.lastUserPrompt()).contains(WEEKLY_KEY + " = 3");
        assertThat(chat.lastSystemPrompt()).contains("use them instead of a number written in an excerpt");
    }

    @Test
    void changedPayrollAndApprovalSettingsReachTheModelToo() throws Exception {
        setPolicy("payroll.personal_deduction", null, "17000000", LocalDate.now(clock));
        setPolicy("approval.leave_hr_step_min_days", null, "5", LocalDate.now(clock));

        ask(hr, "Mức giảm trừ cho bản thân khi tính thuế thu nhập cá nhân là bao nhiêu?").andExpect(status().isOk());
        assertThat(chat.lastUserPrompt()).contains("payroll.personal_deduction = 17000000");

        ask(hr, "Đơn nghỉ phép từ bao nhiêu ngày thì cần HR duyệt thêm?").andExpect(status().isOk());
        assertThat(chat.lastUserPrompt()).contains("approval.leave_hr_step_min_days = 5");
    }

    @Test
    void aChangeScheduledForLaterIsAnnouncedWithItsDate() throws Exception {
        LocalDate later = LocalDate.now(clock).plusDays(10);
        setPolicy(WEEKLY_KEY, null, "2", later);

        ask(hr, WFH_QUESTION).andExpect(status().isOk());

        assertThat(chat.lastUserPrompt()).contains(WEEKLY_KEY + " = 1; upcoming: 2 from " + later);
    }

    @Test
    void theValueOfTheCallersOwnOfficeWinsAndAnAdminWithoutProfileGetsTheCompanyValue() throws Exception {
        setPolicy(WEEKLY_KEY, hanoi, "5", LocalDate.now(clock));

        ask(hr, WFH_QUESTION).andExpect(status().isOk());
        assertThat(chat.lastUserPrompt()).contains(WEEKLY_KEY + " = 5");

        ask(admin, WFH_QUESTION).andExpect(status().isOk());
        assertThat(chat.lastUserPrompt()).contains(WEEKLY_KEY + " = 1");
    }

    @Test
    void technicalParametersAreNeverPutInThePrompt() throws Exception {
        // Đoạn chấm công trong tài liệu có nhắc tên tham số chống chấm trùng; giá trị của nó vẫn không được đưa vào
        ask(hr, "Chấm lại trong vòng bao lâu sau lần trước thì không ghi thêm? Ngưỡng nhận diện khuôn mặt là bao nhiêu?")
                .andExpect(status().isOk());

        assertThat(chat.calls()).isPositive();
        String prompt = chat.lastUserPrompt();
        String currentValues = prompt.substring(prompt.indexOf("<current_values>"), prompt.indexOf("</current_values>"));
        assertThat(currentValues).doesNotContain("face.", "duplicate_punch_window");
    }

    @Test
    void anAnswerShowsTheCurrentValueOfTheParametersOfTheSourcesUsed() throws Exception {
        setPolicy(WEEKLY_KEY, null, "3", LocalDate.now(clock));
        chat.respondWith(prompt -> {
            // Chọn đoạn có nhắc khóa tham số tuần
            var matcher = java.util.regex.Pattern.compile("\\[(remote-work#\\d+)]\\s*\\([^\\n]*\\)\\n[^\\[]*?`" + WEEKLY_KEY + "`")
                    .matcher(prompt);
            String id = matcher.find() ? matcher.group(1) : "none";
            return "{\"answered\":true,\"answer\":\"Up to 3\",\"sourceIds\":[\"" + id + "\"]}";
        });

        ask(hr, WFH_QUESTION)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answered").value(true))
                .andExpect(jsonPath("$.data.parameters[?(@.key == '" + WEEKLY_KEY + "')].value").value("3"));
    }

    @Test
    void askingTooOftenIsLimitedPerUserWith429AndRetryAfter() throws Exception {
        for (int i = 0; i < 5; i++) {
            ask(hr, WFH_QUESTION).andExpect(status().isOk());
        }

        ask(hr, WFH_QUESTION).andExpect(status().isTooManyRequests()).andExpect(header().exists("Retry-After"));
        // Người khác không bị ảnh hưởng bởi giới hạn riêng của HR
        ask(admin, WFH_QUESTION).andExpect(status().isOk());
    }

    @Test
    void aProviderFailureIsA503WithItsOwnCode() throws Exception {
        chat.failWith(new BusinessException(ErrorCode.AI_SERVICE_UNAVAILABLE));

        ask(hr, WFH_QUESTION).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("AI_SERVICE_UNAVAILABLE"));
    }

    @Test
    void whenTheQuestionEmbeddingFailsTheAnswerStillComesFromKeywords() throws Exception {
        embeddings.failWith(new BusinessException(ErrorCode.AI_SERVICE_UNAVAILABLE));

        ask(hr, WFH_QUESTION).andExpect(status().isOk()).andExpect(jsonPath("$.data.answered").value(true));
    }

    @Test
    void invalidQuestionsAreRejected() throws Exception {
        ask(hr, "   ").andExpect(status().isBadRequest());
        ask(hr, "x".repeat(501)).andExpect(status().isBadRequest());
        send(post(API), hr, Map.of("question", "ok", "history", java.util.Collections.nCopies(21,
                Map.of("question", "q", "answer", "a")))).andExpect(status().isBadRequest());
    }

    @Test
    void theStatusSaysHowDocumentsAreSearched() throws Exception {
        send(get(API + "/status"), hr)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.mode").value("HYBRID"))
                .andExpect(jsonPath("$.data.documents").value(15))
                .andExpect(jsonPath("$.data.chunks").isNumber());
    }

    // ===== Bảng tin =====

    private static final String NEWS_QUESTION = "Giải cầu lông Zephyr tổ chức ở đâu?";
    private static final String NEWS_CONTENT = "Giải cầu lông Zephyr tổ chức tại nhà thi đấu, mã đăng ký ZETA-77.";

    @Test
    void anAnswerFromTheBulletinBoardSaysWhichPostItCameFrom() throws Exception {
        UUID post = article("PUBLISHED", "COMPANY", null, null, 1, false, NEWS_CONTENT);
        answerFromTheBoard();

        ask(an, NEWS_QUESTION)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answered").value(true))
                .andExpect(jsonPath("$.data.sources[0].type").value("ANNOUNCEMENT"))
                .andExpect(jsonPath("$.data.sources[0].announcementId").value(post.toString()))
                .andExpect(jsonPath("$.data.sources[0].publishedOn").isNotEmpty())
                .andExpect(jsonPath("$.data.sources[0].section").value("Bảng tin › Giải cầu lông Zephyr"));
        assertThat(chat.lastUserPrompt()).contains("Announcement posted ", "ZETA-77");
    }

    @Test
    void aPostForAnotherOfficeOrDepartmentNeverReachesTheModel() throws Exception {
        UUID danang = UUID.randomUUID();
        UUID accounting = UUID.randomUUID();
        employees.ensureOrgUnits(danang, accounting, null, null);
        User binh = people.member("qa.binh@test.com", RoleCodes.EMPLOYEE, accounting, null, danang);
        article("PUBLISHED", "OFFICE", hanoi, null, 1, false, NEWS_CONTENT);
        article("PUBLISHED", "DEPARTMENT", null, ptpm, 1, false, NEWS_CONTENT.replace("ZETA-77", "OMEGA-88"));

        ask(an, NEWS_QUESTION).andExpect(status().isOk());
        assertThat(chat.lastUserPrompt()).contains("ZETA-77", "OMEGA-88");

        chat.reset();
        ask(binh, NEWS_QUESTION).andExpect(status().isOk());
        assertNeverSent("ZETA-77", "OMEGA-88");

        chat.reset();
        ask(admin, NEWS_QUESTION).andExpect(status().isOk());
        assertNeverSent("ZETA-77", "OMEGA-88");
    }

    @Test
    void draftsAndRemovedPostsAreNotUsedAndAnEditIsSeenAtOnce() throws Exception {
        article("DRAFT", "COMPANY", null, null, 1, false, NEWS_CONTENT.replace("ZETA-77", "DRAFT-11"));
        article("REMOVED", "COMPANY", null, null, 1, false, NEWS_CONTENT.replace("ZETA-77", "GONE-22"));
        UUID live = article("PUBLISHED", "COMPANY", null, null, 1, false, NEWS_CONTENT);

        ask(an, NEWS_QUESTION).andExpect(status().isOk());
        assertThat(chat.lastUserPrompt()).contains("ZETA-77").doesNotContain("DRAFT-11", "GONE-22");

        jdbcTemplate.update("UPDATE announcements SET content = ? WHERE id = ?",
                NEWS_CONTENT.replace("ZETA-77", "NEW-33"), live);
        entityManager.clear();
        ask(an, NEWS_QUESTION).andExpect(status().isOk());
        assertThat(chat.lastUserPrompt()).contains("NEW-33").doesNotContain("ZETA-77");
    }

    @Test
    void anOldPostIsLeftOutUnlessItIsPinned() throws Exception {
        article("PUBLISHED", "COMPANY", null, null, 25 * 31, false, NEWS_CONTENT.replace("ZETA-77", "OLD-44"));
        article("PUBLISHED", "COMPANY", null, null, 25 * 31, true, NEWS_CONTENT.replace("ZETA-77", "PIN-55"));

        ask(an, NEWS_QUESTION).andExpect(status().isOk());

        assertThat(chat.lastUserPrompt()).contains("PIN-55").doesNotContain("OLD-44");
    }

    @Test
    void askingWhatIsNewGivesTheLatestPosts() throws Exception {
        article("PUBLISHED", "COMPANY", null, null, 2, false, NEWS_CONTENT);
        answerFromTheBoard();

        ask(an, "Có thông báo gì mới không?")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.answered").value(true));

        assertThat(chat.lastUserPrompt()).contains("ZETA-77");
    }

    @Test
    void askingWhichEventsAreComingListsThePostsOfThatCategory() throws Exception {
        article("PUBLISHED", "COMPANY", null, null, 2, false, NEWS_CONTENT);

        ask(an, "Sắp tới có sự kiện gì?").andExpect(status().isOk());

        assertThat(chat.lastUserPrompt()).contains("ZETA-77");
    }

    @Test
    void askingToSeeTheBoardSendsOnlyPostsWithTheirCategory() throws Exception {
        article("PUBLISHED", "COMPANY", null, null, 2, false, NEWS_CONTENT);

        ask(an, "Tôi hỏi gì được về bảng tin?").andExpect(status().isOk());

        assertThat(chat.lastUserPrompt()).contains("ZETA-77", "category Sự kiện")
                .doesNotContain("Danh mục chính sách", ".md ›");
    }

    @Test
    void askingWhatTheAssistantDoesSendsBothThePolicyCatalogAndThePosts() throws Exception {
        article("PUBLISHED", "COMPANY", null, null, 2, false, NEWS_CONTENT);

        ask(an, "Bạn giúp được gì?").andExpect(status().isOk());

        assertThat(chat.lastUserPrompt()).contains("Danh mục chính sách", "ZETA-77");
        assertThat(chat.lastSystemPrompt()).contains("You cannot see the employee's own records");
    }

    // ===== Công cụ =====

    private UUID article(String state, String audience, UUID officeId, UUID departmentId, int daysAgo, boolean pinned,
                      String content) {
        UUID id = UUID.randomUUID();
        jdbcTemplate.update("""
                        INSERT INTO announcements (id, title, content, category_id, status, pinned, audience_type,
                                                   office_id, department_id, published_at)
                        VALUES (?, 'Giải cầu lông Zephyr', ?, '00000000-0000-0000-0000-00000000c002', ?, ?, ?, ?, ?, ?)
                        """, id, content, state, pinned, audience, officeId, departmentId,
                "DRAFT".equals(state) ? null : Timestamp.from(clock.instant().minus(Duration.ofDays(daysAgo))));
        return id;
    }

    private void answerFromTheBoard() {
        chat.respondWith(prompt -> {
            var matcher = java.util.regex.Pattern.compile("\\[(news-\\d+#\\d+)]").matcher(prompt);
            String id = matcher.find() ? matcher.group(1) : "none";
            return "{\"answered\":true,\"answer\":\"From the board\",\"sourceIds\":[\"" + id + "\"]}";
        });
    }

    /** Câu hỏi có thể bị từ chối mà không gọi mô hình; nếu có gọi thì prompt không được chứa các chuỗi này. */
    private void assertNeverSent(String... secrets) {
        if (chat.calls() > 0) {
            assertThat(chat.lastUserPrompt()).doesNotContain(secrets);
        }
    }

    private ResultActions ask(User actor, String question) throws Exception {
        return send(post(API), actor, Map.of("question", question, "history", List.of()));
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                               User actor) throws Exception {
        return send(request, actor, null);
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                               User actor, Object body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body));
        }
        return mockMvc.perform(request);
    }

    /** Chèn giá trị chính sách trực tiếp (không qua API quản trị) rồi xóa cache như khi HR đổi. */
    private void setPolicy(String key, UUID officeId, String value, LocalDate validFrom) {
        jdbcTemplate.update("INSERT INTO policy_values (policy_key, office_id, value, valid_from) VALUES (?, ?, ?, ?)",
                key, officeId, value, validFrom);
        policySettings.evict();
    }
}
