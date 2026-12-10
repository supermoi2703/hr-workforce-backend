package com.hrmworkforce.backend.modules.project.ai;

import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.infrastructure.mail.MailService;
import com.hrmworkforce.backend.modules.ai.llm.ChatGateway;
import com.hrmworkforce.backend.modules.project.ai.AssistantIntentParser.Parsed;
import com.hrmworkforce.backend.modules.project.ai.AssistantIntentParser.SkillAsk;
import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.ProfileSkill;
import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.Understood;
import com.hrmworkforce.backend.modules.project.enums.SuggestionScope;
import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.TaskProfileRequest;
import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.TaskProfileResponse;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.service.ProjectWorkAccess;
import com.hrmworkforce.backend.support.TestcontainersConfiguration;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Đánh giá trợ lý phân bổ AI với Gemini THẬT: phần A (đoán nhóm công việc + kỹ năng, {@code
 * evaluateTaskProfilesAgainstTheRealModel}) và phần B (câu hỏi → điều kiện, {@code evaluateAssistantQuestions}). Cổng đạt và cách đọc kết quả:
 * {@code docs/ai-eval/allocation-assistant.md}.
 * <p>
 * CHẠY TAY, CI tự bỏ qua (không có khoá):
 * <pre>
 *   $env:GEMINI_API_KEY = "..."         # khoá của bạn, không commit
 *   ./mvnw test "-Dtest=AllocationAiEvalTest#evaluateTaskProfilesAgainstTheRealModel"   # phần A, 20 lần gọi
 *   ./mvnw test "-Dtest=AllocationAiEvalTest#evaluateAssistantQuestions"               # phần B, 32 lần gọi
 * </pre>
 * Hai phần nên chạy vào hai ngày khác nhau (hạn mức gói miễn phí khoảng 20 lần gọi / ngày / mô hình).
 * Danh mục kỹ năng lấy từ {@code scripts/dev/demo-skills.sql}, nhóm công việc từ migration. Báo cáo ghi ở
 * {@code target/ai-eval/task-profile-report.md}. Giãn cách giữa các ca bằng {@code AI_EVAL_DELAY_MS} (mặc định 6500)
 * để không chạm hạn mức gói miễn phí; 20 ca tốn 20 lần gọi chat + 21 lần embedding.
 */
@Tag("ai-eval")
@EnabledIfEnvironmentVariable(named = "GEMINI_API_KEY", matches = ".+")
@SpringBootTest(properties = {
        "app.ai.allocation-assistant.enabled=true",
        // Không lập chỉ mục hỏi đáp chính sách lúc khởi động: đỡ tốn hạn mức embedding
        "app.ai.policy-qa.enabled=false",
        "app.ai.allocation-assistant.rate-per-user-per-minute=1000",
        "app.ai.allocation-assistant.rate-per-minute-total=1000",
        // Embedding thật: dùng ngưỡng mặc định, không dùng giá trị hạ thấp của application-test.yaml
        "app.ai.allocation-assistant.min-skill-cosine=0.6",
        "app.ai.allocation-assistant.min-category-cosine=0.55",
        "app.ai.allocation-assistant.min-skill-match-cosine=0.7",
        "app.ai.allocation-assistant.min-text-cosine=0.62"
})
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class AllocationAiEvalTest {

    private static final Path CASES = Path.of("docs/ai-eval/task-profile-cases.json");
    private static final Path SKILL_SCRIPT = Path.of("scripts/dev/demo-skills.sql");
    private static final Path REPORT = Path.of("target/ai-eval/task-profile-report.md");
    private static final Path ASSISTANT_CASES = Path.of("docs/ai-eval/allocation-assistant-cases.json");
    private static final Path ASSISTANT_REPORT = Path.of("target/ai-eval/assistant-report.md");
    private static final UUID PROJECT = UUID.randomUUID();

    @Autowired
    private TaskProfileService service;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private JsonMapper jsonMapper;
    @Autowired
    private ChatGateway chat;
    @MockitoBean
    private ProjectWorkAccess access;
    @MockitoBean
    private CurrentUserProvider currentUser;
    @MockitoBean
    private MailService mailService;

    private record Outcome(String id, boolean categoryOk, String expectedCategories, String category,
                           Set<String> expected, Set<String> acceptable, List<String> predicted, String source,
                           long latencyMs) {

        long hits() {
            return expected.stream().filter(predicted::contains).count();
        }

        long correct() {
            return predicted.stream().filter(code -> expected.contains(code) || acceptable.contains(code)).count();
        }
    }

    @Test
    void evaluateTaskProfilesAgainstTheRealModel() throws Exception {
        when(access.load(any())).thenReturn(new Project());
        when(currentUser.userId()).thenReturn(UUID.randomUUID());
        loadSkillCatalog();
        Map<UUID, String> skillCodes = codes("select id, code from skills");
        Map<UUID, String> categoryCodes = codes("select id, code from work_categories");
        long delayMs = Long.parseLong(System.getenv().getOrDefault("AI_EVAL_DELAY_MS", "6500"));

        List<Outcome> outcomes = new ArrayList<>();
        for (JsonNode node : jsonMapper.readTree(Files.readString(CASES)).path("cases")) {
            outcomes.add(run(node, skillCodes, categoryCodes));
            Thread.sleep(delayMs);
        }

        String report = report(outcomes);
        Files.createDirectories(REPORT.getParent());
        Files.writeString(REPORT, report);
        System.out.println(report);

        double categoryRate = 100.0 * outcomes.stream().filter(Outcome::categoryOk).count() / outcomes.size();
        double recall = 100.0 * outcomes.stream().mapToLong(Outcome::hits).sum()
                / outcomes.stream().mapToLong(o -> o.expected().size()).sum();
        long predicted = outcomes.stream().mapToLong(o -> o.predicted().size()).sum();
        double precision = predicted == 0 ? 0 : 100.0 * outcomes.stream().mapToLong(Outcome::correct).sum() / predicted;
        assertThat(categoryRate).as("nhóm công việc đúng, xem %s", REPORT).isGreaterThanOrEqualTo(80.0);
        assertThat(recall).as("độ phủ kỹ năng, xem %s", REPORT).isGreaterThanOrEqualTo(70.0);
        assertThat(precision).as("độ chính xác kỹ năng, xem %s", REPORT).isGreaterThanOrEqualTo(70.0);
    }

    private Outcome run(JsonNode node, Map<UUID, String> skillCodes, Map<UUID, String> categoryCodes) {
        String description = node.path("description").asString("");
        long start = System.currentTimeMillis();
        TaskProfileResponse result = service.profile(PROJECT,
                new TaskProfileRequest(node.path("title").asString(""), description));
        long latency = System.currentTimeMillis() - start;

        String category = result.category() == null ? null : categoryCodes.get(result.category().id());
        List<String> allowedCategories = new ArrayList<>();
        node.path("categories").forEach(c -> allowedCategories.add(c.isNull() ? null : c.asString("")));
        List<String> predicted = result.skills().stream().map(ProfileSkill::skillId).map(skillCodes::get).toList();
        assertThat(predicted).as("mọi kỹ năng trả về đều có trong danh mục").doesNotContainNull();
        return new Outcome(node.path("id").asString(""), allowedCategories.contains(category),
                String.valueOf(allowedCategories), category, codes(node.path("skills")), codes(node.path("acceptable")),
                predicted, result.source().name(), latency);
    }

    /** Chạy riêng câu INSERT danh mục kỹ năng của script demo (phần còn lại cần tài khoản demo). */
    private void loadSkillCatalog() throws Exception {
        Matcher matcher = Pattern.compile("(INSERT INTO skills .*?ON CONFLICT DO NOTHING)", Pattern.DOTALL)
                .matcher(Files.readString(SKILL_SCRIPT));
        assertThat(matcher.find()).as("câu INSERT danh mục trong %s", SKILL_SCRIPT).isTrue();
        jdbc.execute(matcher.group(1));
    }

    private Map<UUID, String> codes(String sql) {
        Map<UUID, String> result = new HashMap<>();
        jdbc.query(sql, rs -> {
            result.put(rs.getObject(1, UUID.class), rs.getString(2));
        });
        return result;
    }

    private static Set<String> codes(JsonNode list) {
        Set<String> result = new HashSet<>();
        list.forEach(code -> result.add(code.asString("").toUpperCase(Locale.ROOT)));
        return result;
    }

    private static String report(List<Outcome> outcomes) {
        long categoryOk = outcomes.stream().filter(Outcome::categoryOk).count();
        long expected = outcomes.stream().mapToLong(o -> o.expected().size()).sum();
        long hits = outcomes.stream().mapToLong(Outcome::hits).sum();
        long predicted = outcomes.stream().mapToLong(o -> o.predicted().size()).sum();
        long correct = outcomes.stream().mapToLong(Outcome::correct).sum();
        long ai = outcomes.stream().filter(o -> o.source().equals("AI")).count();
        List<Long> latencies = outcomes.stream().map(Outcome::latencyMs).sorted().toList();
        long p95 = latencies.isEmpty() ? 0
                : latencies.get(Math.max(0, (int) Math.ceil(0.95 * latencies.size()) - 1));

        StringBuilder text = new StringBuilder("# Đánh giá đoán kỹ năng (phần A)\n\n");
        text.append("| Chỉ số | Kết quả | Cổng |\n|---|---|---|\n");
        text.append("| Nhóm công việc đúng | %d/%d (%.0f%%) | ≥ 80%% |\n".formatted(categoryOk, outcomes.size(),
                100.0 * categoryOk / outcomes.size()));
        text.append("| Độ phủ kỹ năng | %d/%d (%.0f%%) | ≥ 70%% |\n".formatted(hits, expected, 100.0 * hits / expected));
        text.append("| Độ chính xác kỹ năng | %d/%d (%.0f%%) | ≥ 70%% |\n".formatted(correct, predicted,
                predicted == 0 ? 0 : 100.0 * correct / predicted));
        text.append("| Ca do LLM trả lời (còn lại: chỉ tìm kiếm) | %d/%d | |\n".formatted(ai, outcomes.size()));
        text.append("| Thời gian p95 | %d ms | |\n\n".formatted(p95));
        text.append("| Ca | Nhóm | Chấp nhận | Kỹ năng đoán | Cần có | Nguồn | ms |\n|---|---|---|---|---|---|---|\n");
        for (Outcome o : outcomes) {
            text.append("| %s | %s%s | %s | %s | %s | %s | %d |\n".formatted(o.id(), o.category(),
                    o.categoryOk() ? "" : " ❌", o.expectedCategories(), String.join(", ", o.predicted()),
                    String.join(", ", o.expected()), o.source(), o.latencyMs()));
        }
        return text.toString();
    }

    // ===== Phần B: câu hỏi → điều kiện

    private record Answered(String id, String type, String question, boolean intentOk, boolean allOk,
                            String detail, long latencyMs) {
    }

    @Test
    void evaluateAssistantQuestions() throws Exception {
        JsonNode root = jsonMapper.readTree(Files.readString(ASSISTANT_CASES));
        LocalDate today = LocalDate.parse(root.path("today").asString(""));
        List<String> offices = new ArrayList<>();
        root.path("offices").forEach(office -> offices.add(office.asString("")));
        long delayMs = Long.parseLong(System.getenv().getOrDefault("AI_EVAL_DELAY_MS", "6500"));

        // AI_EVAL_ONLY=id1,id2: chỉ chạy lại vài ca (tiết kiệm hạn mức); cổng đạt vẫn tính trên các ca đã chạy
        Set<String> only = new HashSet<>();
        for (String id : System.getenv().getOrDefault("AI_EVAL_ONLY", "").split(",")) {
            if (!id.isBlank()) {
                only.add(id.strip());
            }
        }
        List<Answered> outcomes = new ArrayList<>();
        for (JsonNode node : root.path("cases")) {
            if (!only.isEmpty() && !only.contains(node.path("id").asString(""))) {
                continue;
            }
            outcomes.add(ask(node, today, offices));
            Thread.sleep(delayMs);
        }
        String report = assistantReport(outcomes);
        Files.createDirectories(ASSISTANT_REPORT.getParent());
        Files.writeString(ASSISTANT_REPORT, report);
        System.out.println(report);

        double intentRate = 100.0 * outcomes.stream().filter(Answered::intentOk).count() / outcomes.size();
        double allRate = 100.0 * outcomes.stream().filter(Answered::allOk).count() / outcomes.size();
        long outOfScope = outcomes.stream().filter(o -> o.type().equals("UNSUPPORTED")).count();
        long outPassed = outcomes.stream().filter(o -> o.type().equals("UNSUPPORTED") && o.allOk()).count();
        assertThat(intentRate).as("đúng kiểu câu, xem %s", ASSISTANT_REPORT).isGreaterThanOrEqualTo(90.0);
        assertThat(allRate).as("điều kiện đúng hoàn toàn, xem %s", ASSISTANT_REPORT).isGreaterThanOrEqualTo(80.0);
        assertThat(outPassed).as("câu ngoài phạm vi trả UNSUPPORTED").isEqualTo(outOfScope);
    }

    private Answered ask(JsonNode node, LocalDate today, List<String> offices) {
        String question = node.path("question").asString("");
        String openTask = node.path("openTask").isString() ? node.path("openTask").asString("") : null;
        List<Understood> previous = new ArrayList<>();
        node.path("previous").forEach(turn -> previous.add(understood(turn)));
        long start = System.currentTimeMillis();
        Parsed parsed;
        try {
            parsed = AssistantIntentParser.read(chat.completeJson(AssistantIntentParser.SYSTEM_PROMPT,
                    AssistantIntentParser.userPrompt(question, today, offices, openTask, previous)).text());
        } catch (RuntimeException e) {
            return new Answered(node.path("id").asString(""), node.path("type").asString(""), question, false, false,
                    "lỗi: " + e.getClass().getSimpleName(), System.currentTimeMillis() - start);
        }
        long latency = System.currentTimeMillis() - start;
        JsonNode expect = node.path("expect");
        List<String> wrong = new ArrayList<>();
        boolean intentOk = parsed.intent().name().equals(expect.path("intent").asString(""));
        if (!intentOk) {
            wrong.add("intent=" + parsed.intent());
        }
        check(expect, "taskKey", parsed.taskKey(), wrong);
        check(expect, "headcount", parsed.headcount(), wrong);
        check(expect, "hours", parsed.hours(), wrong);
        check(expect, "scope", parsed.scope() == null ? null : parsed.scope().name(), wrong);
        check(expect, "from", parsed.from() == null ? null : parsed.from().toString(), wrong);
        check(expect, "to", parsed.to() == null ? null : parsed.to().toString(), wrong);
        if (expect.has("office") && (parsed.office() == null
                || !compact(parsed.office()).contains(compact(expect.path("office").asString(""))))) {
            wrong.add("office=" + parsed.office());
        }
        if (expect.path("hasDescription").asBoolean(false) && parsed.workDescription() == null) {
            wrong.add("workDescription=null");
        }
        for (JsonNode skill : expect.path("skills")) {
            String name = compact(skill.path("name").asString(""));
            SkillAsk found = parsed.skills().stream().filter(s -> compact(s.name()).equals(name)).findFirst()
                    .orElse(null);
            if (found == null) {
                wrong.add("thiếu kỹ năng " + skill.path("name").asString(""));
            } else if (skill.has("minLevel") && !Objects.equals(
                    skill.path("minLevel").isNull() ? null : skill.path("minLevel").asInt(), found.minLevel())) {
                wrong.add(found.name() + " mức " + found.minLevel());
            }
        }
        // Câu hỏi mới sau một lượt khác: không được mang kỹ năng của lượt trước sang
        for (JsonNode absent : expect.path("absentSkills")) {
            String name = compact(absent.asString(""));
            if (parsed.skills().stream().anyMatch(s -> compact(s.name()).equals(name))) {
                wrong.add("thừa kỹ năng " + absent.asString(""));
            }
        }
        return new Answered(node.path("id").asString(""), node.path("type").asString(""), question, intentOk,
                wrong.isEmpty(), String.join("; ", wrong), latency);
    }

    private static void check(JsonNode expect, String field, Object actual, List<String> wrong) {
        if (!expect.has(field)) {
            return;
        }
        // null trong ca: câu không nói tới, không được tự điền (hay mang từ lượt trước)
        if (expect.path(field).isNull()) {
            if (actual != null) {
                wrong.add(field + "=" + actual);
            }
            return;
        }
        String wanted = expect.path(field).asString(String.valueOf(expect.path(field)));
        if (actual == null || !String.valueOf(actual).equalsIgnoreCase(wanted)) {
            wrong.add(field + "=" + actual);
        }
    }

    private static Understood understood(JsonNode turn) {
        List<ProfileSkill> skills = new ArrayList<>();
        turn.path("skills").forEach(skill -> skills.add(new ProfileSkill(UUID.randomUUID(),
                skill.path("name").asString(""), skill.has("minLevel") ? skill.path("minLevel").asInt() : null)));
        return new Understood(turn.path("intent").asString(""), null, false, null, skills, List.of(),
                turn.has("headcount") ? turn.path("headcount").asInt() : null, null,
                turn.has("scope") ? SuggestionScope.valueOf(turn.path("scope").asString("")) : null, null, null,
                turn.has("from") ? LocalDate.parse(turn.path("from").asString("")) : null,
                turn.has("to") ? LocalDate.parse(turn.path("to").asString("")) : null);
    }

    private static String compact(String text) {
        return CatalogText.fold(text).replaceAll("[^a-z0-9]", "");
    }

    private static String assistantReport(List<Answered> outcomes) {
        long intentOk = outcomes.stream().filter(Answered::intentOk).count();
        long allOk = outcomes.stream().filter(Answered::allOk).count();
        long outOfScope = outcomes.stream().filter(o -> o.type().equals("UNSUPPORTED")).count();
        long outPassed = outcomes.stream().filter(o -> o.type().equals("UNSUPPORTED") && o.allOk()).count();
        List<Long> latencies = outcomes.stream().map(Answered::latencyMs).sorted().toList();
        long p95 = latencies.isEmpty() ? 0
                : latencies.get(Math.max(0, (int) Math.ceil(0.95 * latencies.size()) - 1));
        StringBuilder text = new StringBuilder("# Đánh giá trợ lý hỏi bằng câu (phần B)\n\n");
        text.append("| Chỉ số | Kết quả | Cổng |\n|---|---|---|\n");
        text.append("| Đúng kiểu câu | %d/%d (%.0f%%) | ≥ 90%% |\n".formatted(intentOk, outcomes.size(),
                100.0 * intentOk / outcomes.size()));
        text.append("| Điều kiện đúng hoàn toàn | %d/%d (%.0f%%) | ≥ 80%% |\n".formatted(allOk, outcomes.size(),
                100.0 * allOk / outcomes.size()));
        text.append("| Câu ngoài phạm vi → UNSUPPORTED | %d/%d | tất cả |\n".formatted(outPassed, outOfScope));
        text.append("| Thời gian p95 | %d ms | |\n\n".formatted(p95));
        text.append("| Ca | Nhóm | Kiểu câu | Điều kiện | Sai | ms |\n|---|---|---|---|---|---|\n");
        for (Answered o : outcomes) {
            text.append("| %s | %s | %s | %s | %s | %d |\n".formatted(o.id(), o.type(), o.intentOk() ? "✓" : "✗",
                    o.allOk() ? "✓" : "✗", o.detail(), o.latencyMs()));
        }
        return text.toString();
    }
}
