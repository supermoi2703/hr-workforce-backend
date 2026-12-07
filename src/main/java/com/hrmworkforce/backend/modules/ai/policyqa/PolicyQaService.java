package com.hrmworkforce.backend.modules.ai.policyqa;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.ai.llm.ChatGateway;
import com.hrmworkforce.backend.modules.ai.llm.ChatGateway.ChatReply;
import com.hrmworkforce.backend.modules.ai.policyqa.AnnouncementIndex.NewsChunk;
import com.hrmworkforce.backend.modules.ai.policyqa.AnnouncementIndex.NewsResult;
import com.hrmworkforce.backend.modules.ai.policyqa.PolicyIndex.ScoredChunk;
import com.hrmworkforce.backend.modules.ai.policyqa.PolicyIndex.SearchResult;
import com.hrmworkforce.backend.modules.ai.policyqa.dto.PolicyQaDtos.AnswerResponse;
import com.hrmworkforce.backend.modules.ai.policyqa.dto.PolicyQaDtos.AskRequest;
import com.hrmworkforce.backend.modules.ai.policyqa.dto.PolicyQaDtos.ParameterValue;
import com.hrmworkforce.backend.modules.ai.policyqa.dto.PolicyQaDtos.SourceRef;
import com.hrmworkforce.backend.modules.ai.policyqa.dto.PolicyQaDtos.SourceType;
import com.hrmworkforce.backend.modules.ai.policyqa.dto.PolicyQaDtos.StatusResponse;
import com.hrmworkforce.backend.modules.ai.policyqa.dto.PolicyQaDtos.Turn;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Hỏi đáp chính sách (AI-2): tìm đoạn liên quan trong tài liệu và bài bảng tin người hỏi được xem, ghép giá trị tham số
 * hiện hành, nhờ LLM trả lời CHỈ từ đó.
 * <p>
 * Luồng: kiểm tra → bật/tắt → giới hạn tần suất → tìm đoạn → (cả hai nguồn không liên quan: từ chối, KHÔNG gọi LLM) →
 * tham số hiện hành → LLM trả JSON → kiểm tra id nguồn → trả lời.
 * <p>
 * Nguồn do server dựng từ id LLM nêu, id lạ bị bỏ; không còn nguồn hợp lệ thì coi như không trả lời được, nên LLM
 * không thể bịa nguồn. Không ghi nội dung câu hỏi vào log.
 */
@Slf4j
@Service
public class PolicyQaService {

    /** Hỏi nối tiếp: tìm đoạn theo cả câu hỏi trước đó, vì "thế thử việc thì sao?" một mình không đủ nghĩa. */
    private static final int HISTORY_CHARS_FOR_SEARCH = 300;
    private static final int MIN_STANDALONE_TOKENS = 3;
    /** Tìm thêm theo mạch trò chuyện: số câu hỏi trước được ghép và số đoạn được nối thêm cho mỗi nguồn. */
    private static final int CONTEXT_QUESTIONS = 2;
    private static final int CONTEXT_EXTRA_CHUNKS = 2;
    private static final List<String> FOLLOW_UP_MARKERS = List.of(
            "thi sao", "the con", "vay con", "con thi", "the thi", "truong hop do", "nhu vay", "cai do", "vu do",
            "what about", "how about", "and if", "in that case");

    private final PolicyQaProperties properties;
    private final ChatGateway chat;
    private final PolicyIndex index;
    private final AnnouncementIndex announcements;
    private final PolicyParameterResolver parameterResolver;
    private final PolicyQaPromptBuilder promptBuilder;
    private final PolicyQaRateLimiter rateLimiter;
    private final CurrentUserProvider currentUser;
    private final OrgQueryService orgQuery;
    private final Clock clock;
    private final JsonMapper json = JsonMapper.builder().build();

    public PolicyQaService(PolicyQaProperties properties, ChatGateway chat, PolicyIndex index,
                           AnnouncementIndex announcements, PolicyParameterResolver parameterResolver, PolicyQaPromptBuilder promptBuilder,
                           PolicyQaRateLimiter rateLimiter, CurrentUserProvider currentUser,
                           OrgQueryService orgQuery, Clock clock) {
        this.properties = properties;
        this.chat = chat;
        this.index = index;
        this.announcements = announcements;
        this.parameterResolver = parameterResolver;
        this.promptBuilder = promptBuilder;
        this.rateLimiter = rateLimiter;
        this.currentUser = currentUser;
        this.orgQuery = orgQuery;
        this.clock = clock;
    }

    public boolean enabled() {
        return properties.enabled() && chat.available();
    }

    public StatusResponse status() {
        return new StatusResponse(enabled(), index.mode().name(), index.documentCount(), index.chunkCount(),
                chat.modelName(), index.embeddingModel());
    }

    public AnswerResponse ask(AskRequest request) {
        Instant start = clock.instant();
        String question = request.question().strip();
        if (question.isEmpty() || question.length() > properties.maxQuestionLength()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "The question must be 1 to " + properties.maxQuestionLength() + " characters");
        }
        if (!enabled()) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED);
        }
        UUID userId = currentUser.userId();
        rateLimiter.check(userId);

        List<Turn> history = recentHistory(request.history());
        index.ensureReady();
        String text = searchText(question, history);
        float[] queryVector = index.embedQuery(text);
        SearchResult found = index.search(text, queryVector);
        NewsResult board = searchBoard(question, text, queryVector);
        List<ScoredChunk> policy = new ArrayList<>(found.relevant() ? found.chunks() : List.of());
        List<NewsChunk> news = new ArrayList<>(board.chunks());
        if (board.boardOnly() && !news.isEmpty()) {
            // "Cho tôi xem thông báo": đoạn chính sách chỉ trùng chữ, đưa vào chỉ làm mô hình trả lời lạc
            policy.clear();
        } else {
            addFromConversation(question, text, history, board.listing(), policy, news);
        }
        if (policy.isEmpty() && news.isEmpty()) {
            return refused(start, found, "no relevant excerpt");
        }

        LocalDate today = LocalDate.now(clock);
        UUID officeId = currentUser.employeeId().flatMap(orgQuery::officeOf).orElse(null);
        List<PolicyChunk> chunks = policy.stream().map(ScoredChunk::chunk).toList();
        List<ParameterValue> parameters = parameterResolver.resolve(chunks, officeId, today);

        Instant llmStart = clock.instant();
        ChatReply reply = chat.completeJson(promptBuilder.system(),
                promptBuilder.user(today, policy, news, board.incomplete(), parameters, history, question));
        long searchMs = java.time.Duration.between(start, llmStart).toMillis();
        long llmMs = elapsed(llmStart);
        Verdict verdict = parse(reply.text());
        Map<String, NewsChunk> newsById = news.stream()
                .collect(Collectors.toMap(n -> n.chunk().id(), Function.identity()));
        Map<String, PolicyChunk> byId = Stream.concat(chunks.stream(), news.stream().map(NewsChunk::chunk))
                .collect(Collectors.toMap(PolicyChunk::id, Function.identity(), (a, b) -> a));
        List<PolicyChunk> used = verdict.sourceIds().stream().map(byId::get).filter(c -> c != null).toList();
        if (!verdict.answered() || verdict.answer().isBlank() || used.isEmpty()) {
            log(start, found, reply, false, used.size(), searchMs, llmMs);
            return new AnswerResponse(false, "", List.of(), List.of(), elapsed(start));
        }

        Set<String> usedKeys = new LinkedHashSet<>();
        used.forEach(c -> usedKeys.addAll(c.parameterKeys()));
        List<ParameterValue> shown = parameters.stream().filter(p -> usedKeys.contains(p.key())).toList();
        List<SourceRef> sources = used.stream().map(c -> source(c, newsById.get(c.id()))).toList();
        log(start, found, reply, true, used.size(), searchMs, llmMs);
        return new AnswerResponse(true, verdict.answer().strip(), sources, shown, elapsed(start));
    }

    private NewsResult searchBoard(String question, String text, float[] queryVector) {
        return properties.announcementsEnabled()
                ? announcements.search(question, text, queryVector) : NewsResult.NONE;
    }

    /**
     * Câu như "đăng ký trước ngày nào?" đủ từ để tìm riêng nhưng chủ đề nằm ở câu trước. Tìm thêm một lượt kèm các câu
     * hỏi gần nhất và nối vài đoạn mới vào SAU kết quả chính, để đổi chủ đề thì kết quả chính vẫn đứng đầu.
     */
    private void addFromConversation(String question, String text, List<Turn> history, boolean listing,
                                     List<ScoredChunk> policy, List<NewsChunk> news) {
        if (history.isEmpty()) {
            return;
        }
        String context = contextText(question, history);
        if (context.equals(text)) {
            return;
        }
        float[] vector = index.embedQuery(context);
        SearchResult found = index.search(context, vector);
        if (found.relevant()) {
            Set<String> have = policy.stream().map(s -> s.chunk().id()).collect(Collectors.toSet());
            found.chunks().stream().filter(s -> !have.contains(s.chunk().id())).limit(CONTEXT_EXTRA_CHUNKS)
                    .forEach(policy::add);
        }
        // Đang trả danh sách thì không trộn thêm: mã đoạn của danh sách đánh theo thứ tự riêng
        if (!listing) {
            Set<String> have = news.stream().map(n -> n.chunk().id()).collect(Collectors.toSet());
            searchBoard(question, context, vector).chunks().stream()
                    .filter(n -> !have.contains(n.chunk().id())).limit(CONTEXT_EXTRA_CHUNKS).forEach(news::add);
        }
    }

    static String contextText(String question, List<Turn> history) {
        StringBuilder text = new StringBuilder();
        for (Turn turn : history.subList(Math.max(0, history.size() - CONTEXT_QUESTIONS), history.size())) {
            String previous = turn.question().strip();
            text.append(previous, 0, Math.min(previous.length(), HISTORY_CHARS_FOR_SEARCH)).append(' ');
        }
        return text.append(question).toString();
    }

    private static SourceRef source(PolicyChunk chunk, NewsChunk news) {
        return news == null
                ? new SourceRef(chunk.id(), chunk.file(), chunk.section(), chunk.text(), SourceType.POLICY, null, null)
                : new SourceRef(chunk.id(), chunk.file(), chunk.section(), chunk.text(), SourceType.ANNOUNCEMENT,
                        news.announcementId(), news.publishedOn());
    }

    private AnswerResponse refused(Instant start, SearchResult found, String reason) {
        log.info("policy-qa mode={} answered=false reason='{}' latencyMs={}", found.mode(), reason, elapsed(start));
        return new AnswerResponse(false, "", List.of(), List.of(), elapsed(start));
    }

    /** Ghi thời gian, chế độ, số token; KHÔNG ghi câu hỏi hay câu trả lời. */
    private void log(Instant start, SearchResult found, ChatReply reply, boolean answered, int sources,
                     long searchMs, long llmMs) {
        log.info("policy-qa mode={} answered={} sources={} inputTokens={} outputTokens={} searchMs={} llmMs={} latencyMs={}",
                found.mode(), answered, sources, reply.inputTokens(), reply.outputTokens(), searchMs, llmMs,
                elapsed(start));
    }

    private long elapsed(Instant start) {
        return java.time.Duration.between(start, clock.instant()).toMillis();
    }

    private List<Turn> recentHistory(List<Turn> history) {
        if (history == null || history.isEmpty() || properties.maxHistoryTurns() == 0) {
            return List.of();
        }
        int from = Math.max(0, history.size() - properties.maxHistoryTurns());
        return new ArrayList<>(history.subList(from, history.size()));
    }

    /**
     * Câu hỏi độc lập thì tìm bằng chính nó: ghép câu trước vào làm lệch kết quả khi người dùng đổi chủ đề (hỏi lương
     * xong hỏi phép). Chỉ ghép khi câu hiện tại là câu nối tiếp.
     */
    static String searchText(String question, List<Turn> history) {
        if (history.isEmpty() || !isFollowUp(question)) {
            return question;
        }
        String previous = history.get(history.size() - 1).question().strip();
        if (previous.length() > HISTORY_CHARS_FOR_SEARCH) {
            previous = previous.substring(0, HISTORY_CHARS_FOR_SEARCH);
        }
        return previous + " " + question;
    }

    /** Câu nối tiếp: quá ít từ có nghĩa để tự đứng, hoặc có dấu hiệu hỏi tiếp ("thì sao", "thế còn", "what about"). */
    static boolean isFollowUp(String question) {
        if (TextNormalizer.queryTokens(question).size() < MIN_STANDALONE_TOKENS) {
            return true;
        }
        String folded = " " + String.join(" ", TextNormalizer.fold(question).split("[^a-z0-9]+")).strip() + " ";
        return folded.startsWith(" con ") || FOLLOW_UP_MARKERS.stream().anyMatch(marker -> folded.contains(" " + marker + " "));
    }

    record Verdict(boolean answered, String answer, List<String> sourceIds) {
    }

    /** Đọc JSON LLM trả về; hỏng thì coi là lỗi dịch vụ (người dùng hỏi lại), không phải "không trả lời được". */
    Verdict parse(String raw) {
        try {
            JsonNode node = json.readTree(stripFence(raw));
            if (node == null || !node.isObject()) {
                throw new IllegalStateException("not an object");
            }
            List<String> ids = new ArrayList<>();
            for (JsonNode id : node.path("sourceIds")) {
                if (id.isString()) {
                    ids.add(id.stringValue(""));
                }
            }
            return new Verdict(node.path("answered").asBoolean(false), node.path("answer").asString(""), ids);
        } catch (RuntimeException e) {
            log.warn("policy-qa: the model did not return the expected JSON ({})", e.getClass().getSimpleName());
            throw new BusinessException(ErrorCode.AI_SERVICE_UNAVAILABLE);
        }
    }

    /** Một số mô hình bọc JSON trong ```json ... ```. */
    private static String stripFence(String raw) {
        String text = raw.strip();
        if (text.startsWith("```")) {
            int firstNewline = text.indexOf('\n');
            int lastFence = text.lastIndexOf("```");
            if (firstNewline > 0 && lastFence > firstNewline) {
                return text.substring(firstNewline + 1, lastFence).strip();
            }
        }
        return text;
    }
}
