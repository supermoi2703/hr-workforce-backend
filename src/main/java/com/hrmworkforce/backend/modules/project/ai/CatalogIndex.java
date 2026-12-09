package com.hrmworkforce.backend.modules.project.ai;

import com.hrmworkforce.backend.modules.ai.llm.EmbeddingGateway;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.WorkCategoryResponse;
import com.hrmworkforce.backend.modules.project.service.WorkCategoryService;
import com.hrmworkforce.backend.modules.skill.dto.SkillCatalogEntry;
import com.hrmworkforce.backend.modules.skill.service.SkillQueryService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Chỉ mục trong bộ nhớ của danh mục kỹ năng và nhóm công việc, để tìm mục gần nghĩa với chữ của một việc (README
 * module project mục 7.6). Hai cách tìm ghép bằng RRF, như {@code ai/policyqa/PolicyIndex}:
 * <ul>
 *     <li>từ khoá (BM25, bỏ dấu): bắt đúng tên ("React" có trong mô tả);</li>
 *     <li>vector (embedding, cosine): bắt gần nghĩa ("Next.js" → React, "quên mật khẩu qua email" → gửi email).</li>
 * </ul>
 * Danh mục đọc lại mỗi lần tìm (vài chục dòng); đổi (thêm, sửa, ngừng dùng) thì lập lại chỉ mục. Embedding lỗi hoặc
 * chưa có khoá → chỉ từ khoá ({@link Mode#KEYWORD_ONLY}), thử lại sau {@code indexRetryAfterSeconds}.
 * Chỉ gửi ra ngoài tên, loại, mô tả của danh mục và chữ của việc; không có dữ liệu nhân viên.
 */
@Slf4j
@Component
public class CatalogIndex {

    public enum Mode {KEYWORD_ONLY, HYBRID}

    /**
     * Một mục tìm được.
     *
     * @param cosine       độ giống vector (NaN khi lần tìm này không có vector)
     * @param nameCoverage tỷ lệ từ của tên mục có trong câu tìm
     */
    public record Scored<T>(T item, double cosine, double nameCoverage) {
    }

    /**
     * Kết quả tìm.
     *
     * @param categories  mọi nhóm công việc đang dùng, gần nhất trước
     * @param fingerprint dấu vân tay danh mục (đổi khi danh mục đổi; dùng làm khoá bộ nhớ tạm)
     */
    public record Search(List<Scored<SkillCatalogEntry>> skills, List<Scored<WorkCategoryResponse>> categories,
                         Mode mode, String fingerprint) {
    }

    private static final int RRF_K = 60;
    private static final int VECTOR_RANKS = 20;

    private final SkillQueryService skillQueryService;
    private final WorkCategoryService workCategoryService;
    private final EmbeddingGateway embeddings;
    private final AllocationAiProperties properties;
    private final Clock clock;

    private volatile Snapshot snapshot;
    private volatile Instant lastAttempt = Instant.MIN;

    public CatalogIndex(SkillQueryService skillQueryService, WorkCategoryService workCategoryService,
                        EmbeddingGateway embeddings, AllocationAiProperties properties, Clock clock) {
        this.skillQueryService = skillQueryService;
        this.workCategoryService = workCategoryService;
        this.embeddings = embeddings;
        this.properties = properties;
        this.clock = clock;
    }

    private record Snapshot(String fingerprint, List<SkillCatalogEntry> skills, List<WorkCategoryResponse> categories,
                            Bm25 skillWords, Bm25 categoryWords, float[][] skillVectors, float[][] categoryVectors,
                            Mode mode) {
    }

    /** Chế độ của chỉ mục hiện có; chưa lập lần nào thì theo khả năng của cổng embedding. */
    public Mode mode() {
        Snapshot current = snapshot;
        if (current != null) {
            return current.mode();
        }
        return embeddings.available() ? Mode.HYBRID : Mode.KEYWORD_ONLY;
    }

    /** Dấu vân tay của danh mục hiện tại (lập chỉ mục nếu cần), không gọi embedding cho câu tìm. */
    public String fingerprint() {
        return ready().fingerprint();
    }

    /**
     * Tìm kỹ năng và nhóm công việc gần với {@code text}. Một lần embedding cho câu tìm; lỗi thì lần này chỉ dùng từ
     * khoá.
     *
     * @param skillLimit số kỹ năng tối đa trả về
     */
    public Search search(String text, int skillLimit) {
        Snapshot current = ready();
        float[] query = null;
        if (current.mode() == Mode.HYBRID) {
            try {
                query = normalize(embeddings.embed(List.of(text)).get(0));
            } catch (RuntimeException e) {
                log.warn("Embedding of the task text failed, using keyword search for this one: {}", e.getMessage());
            }
        }
        List<Scored<SkillCatalogEntry>> skills = rank(current.skills(), current.skillWords(), current.skillVectors(),
                text, query, skillLimit);
        List<Scored<WorkCategoryResponse>> categories = rank(current.categories(), current.categoryWords(),
                current.categoryVectors(), text, query, current.categories().size());
        return new Search(skills, categories, query != null ? Mode.HYBRID : Mode.KEYWORD_ONLY, current.fingerprint());
    }

    /** Kỹ năng đủ liên quan: tên có đủ trong câu, hoặc vector đủ gần. */
    public boolean relevantSkill(Scored<SkillCatalogEntry> scored) {
        return scored.nameCoverage() >= 1.0 || scored.cosine() >= properties.minSkillCosine();
    }

    /** Nhóm công việc đủ liên quan: phần lớn tên có trong câu, hoặc vector đủ gần. */
    public boolean relevantCategory(Scored<WorkCategoryResponse> scored) {
        return scored.nameCoverage() >= 0.75 || scored.cosine() >= properties.minCategoryCosine();
    }

    /**
     * Một kỹ năng khớp nhất với cụm chữ ngắn (ví dụ "reactjs", "tiếng Nhật") nếu đủ liên quan. Dùng cho trợ lý hỏi
     * đáp: LLM nêu kỹ năng bằng chữ, server đổi sang mã trong danh mục. Theo thứ tự:
     * <ol>
     *     <li>khớp nguyên văn (bỏ dấu, dấu câu, khoảng trắng, chấp nhận đuôi "js": "nextjs" = "Next.js");</li>
     *     <li>mọi từ của cụm có trong tên kỹ năng ("Spring" → Spring Boot, "UI/UX" → Thiết kế UI/UX), tên ngắn nhất
     *     trước;</li>
     *     <li>tìm theo nghĩa với ngưỡng riêng {@code minSkillMatchCosine}, cao hơn ngưỡng của câu dài: cụm 1–2 từ
     *     không có ngữ cảnh nên mức nền đã cao ("COBOL" gần Linux 0,63).</li>
     * </ol>
     * Không đạt bước nào thì rỗng: trợ lý báo kỹ năng không có trong danh mục thay vì đổi sang kỹ năng khác.
     */
    public Optional<SkillCatalogEntry> matchSkill(String phrase) {
        if (phrase == null || phrase.isBlank()) {
            return Optional.empty();
        }
        String wanted = compact(phrase);
        if (wanted.isEmpty()) {
            return Optional.empty();
        }
        List<SkillCatalogEntry> skills = ready().skills();
        for (SkillCatalogEntry skill : skills) {
            String name = compact(skill.name());
            String code = compact(skill.code());
            if (wanted.equals(name) || wanted.equals(code) || wanted.equals(name + "js")
                    || (wanted.endsWith("js") && wanted.substring(0, wanted.length() - 2).equals(name))) {
                return Optional.of(skill);
            }
        }
        List<String> words = tokens(phrase);
        Optional<SkillCatalogEntry> byWords = skills.stream()
                .filter(skill -> tokens(skill.name()).containsAll(words))
                .min(Comparator.comparingInt(skill -> skill.name().length()));
        if (byWords.isPresent()) {
            return byWords;
        }
        return search(phrase.strip(), 1).skills().stream()
                .filter(scored -> scored.cosine() >= properties.minSkillMatchCosine())
                .findFirst().map(Scored::item);
    }

    /**
     * Chữ không có nghĩa với danh mục: mọi mục đều dưới {@code minTextCosine} và không trùng từ nào với tên mục. Chỉ
     * kết luận được khi lần tìm có vector; chỉ từ khoá thì danh sách rỗng đã nói lên điều đó.
     */
    public boolean unrelated(Search found) {
        if (found.mode() != Mode.HYBRID) {
            return found.skills().isEmpty() && found.categories().isEmpty();
        }
        double floor = properties.minTextCosine();
        return found.skills().stream().allMatch(s -> s.nameCoverage() == 0 && !(s.cosine() >= floor))
                && found.categories().stream().allMatch(c -> c.nameCoverage() == 0 && !(c.cosine() >= floor));
    }

    /** Kỹ năng đang dùng theo id, hoặc rỗng (đã ngừng dùng / không có). Đọc danh mục hiện tại, không qua chỉ mục. */
    public Optional<SkillCatalogEntry> skill(UUID id) {
        return skillQueryService.activeSkills().stream().filter(skill -> skill.id().equals(id)).findFirst();
    }

    /**
     * Nhóm công việc đang dùng theo id, hoặc rỗng. Đọc danh mục hiện tại: kỹ năng mặc định của nhóm không nằm trong dấu
     * vân tay của chỉ mục, nên ảnh chụp có thể cũ.
     */
    public Optional<WorkCategoryResponse> category(UUID id) {
        return workCategoryService.list(false).stream().filter(category -> category.id().equals(id)).findFirst();
    }

    /** "Thiết kế UI/UX" → [thiet, ke, ui, ux]: từ không dấu, chữ thường. */
    private static List<String> tokens(String text) {
        return java.util.Arrays.stream(CatalogText.fold(text).split("[^a-z0-9]+")).filter(w -> !w.isEmpty())
                .toList();
    }

    /** "Next.js" → "nextjs", "Tiếng Nhật" → "tiengnhat": chỉ còn chữ, số, không dấu. */
    private static String compact(String text) {
        return text == null ? "" : CatalogText.fold(text).replaceAll("[^a-z0-9]", "");
    }

    private <T> List<Scored<T>> rank(List<T> items, Bm25 words, float[][] vectors, String text, float[] query,
                                     int limit) {
        List<Bm25.Hit> hits = words.search(text);
        double[] cosines = new double[items.size()];
        java.util.Arrays.fill(cosines, Double.NaN);
        List<Integer> vectorOrder = new ArrayList<>();
        if (query != null && vectors != null) {
            for (int i = 0; i < items.size(); i++) {
                cosines[i] = dot(query, vectors[i]);
                vectorOrder.add(i);
            }
            vectorOrder.sort(Comparator.comparingDouble((Integer i) -> cosines[i]).reversed());
        }
        Map<Integer, Double> coverage = new HashMap<>();
        Map<Integer, Double> rrf = new HashMap<>();
        for (int rank = 0; rank < hits.size(); rank++) {
            Bm25.Hit hit = hits.get(rank);
            coverage.put(hit.index(), hit.nameCoverage());
            rrf.merge(hit.index(), 1.0 / (RRF_K + rank + 1), Double::sum);
        }
        for (int rank = 0; rank < vectorOrder.size() && rank < VECTOR_RANKS; rank++) {
            rrf.merge(vectorOrder.get(rank), 1.0 / (RRF_K + rank + 1), Double::sum);
        }
        List<Integer> ranked = new ArrayList<>(rrf.keySet());
        ranked.sort(Comparator.comparingDouble((Integer i) -> rrf.get(i)).reversed()
                .thenComparingInt(i -> i));
        List<Scored<T>> result = new ArrayList<>();
        for (int i = 0; i < ranked.size() && result.size() < limit; i++) {
            int index = ranked.get(i);
            result.add(new Scored<>(items.get(index), cosines[index], coverage.getOrDefault(index, 0.0)));
        }
        return result;
    }

    /** Chỉ mục khớp với danh mục hiện tại; lập lại khi danh mục đổi hoặc tới lúc thử lại embedding. */
    private Snapshot ready() {
        List<SkillCatalogEntry> skills = skillQueryService.activeSkills();
        List<WorkCategoryResponse> categories = workCategoryService.list(false);
        String fingerprint = fingerprint(skills, categories);
        Snapshot current = snapshot;
        boolean retryVectors = current != null && current.mode() == Mode.KEYWORD_ONLY && embeddings.available()
                && Duration.between(lastAttempt, clock.instant())
                .compareTo(Duration.ofSeconds(properties.indexRetryAfterSeconds())) >= 0;
        if (current != null && current.fingerprint().equals(fingerprint) && !retryVectors) {
            return current;
        }
        return rebuild(skills, categories, fingerprint);
    }

    private synchronized Snapshot rebuild(List<SkillCatalogEntry> skills, List<WorkCategoryResponse> categories,
                                          String fingerprint) {
        Snapshot current = snapshot;
        if (current != null && current.fingerprint().equals(fingerprint) && current.mode() == Mode.HYBRID) {
            return current;
        }
        lastAttempt = clock.instant();
        List<String> skillTexts = skills.stream().map(CatalogIndex::skillText).toList();
        List<String> categoryTexts = categories.stream().map(CatalogIndex::categoryText).toList();
        List<Bm25.Doc> skillDocs = new ArrayList<>();
        for (int i = 0; i < skills.size(); i++) {
            skillDocs.add(new Bm25.Doc(skills.get(i).name(), skillTexts.get(i)));
        }
        List<Bm25.Doc> categoryDocs = new ArrayList<>();
        for (int i = 0; i < categories.size(); i++) {
            categoryDocs.add(new Bm25.Doc(categories.get(i).name(), categoryTexts.get(i)));
        }
        Bm25 skillWords = new Bm25(skillDocs);
        Bm25 categoryWords = new Bm25(categoryDocs);
        float[][] skillVectors = null;
        float[][] categoryVectors = null;
        Mode mode = Mode.KEYWORD_ONLY;
        if (embeddings.available() && !(skills.isEmpty() && categories.isEmpty())) {
            try {
                List<String> all = new ArrayList<>(skillTexts);
                all.addAll(categoryTexts);
                List<float[]> raw = embeddings.embed(all);
                skillVectors = vectors(raw.subList(0, skills.size()));
                categoryVectors = vectors(raw.subList(skills.size(), raw.size()));
                mode = Mode.HYBRID;
            } catch (RuntimeException e) {
                log.warn("Embedding of the skill catalog failed, using keyword search only: {}", e.getMessage());
            }
        }
        Snapshot built = new Snapshot(fingerprint, List.copyOf(skills), List.copyOf(categories), skillWords,
                categoryWords, skillVectors, categoryVectors, mode);
        snapshot = built;
        log.info("Allocation AI catalog index ready: {} skills, {} work categories, mode {}", skills.size(),
                categories.size(), mode);
        return built;
    }

    static String skillText(SkillCatalogEntry skill) {
        StringBuilder text = new StringBuilder(skill.name());
        if (skill.category() != null) {
            text.append(" (").append(words(skill.category().name())).append(')');
        }
        if (skill.description() != null && !skill.description().isBlank()) {
            text.append(". ").append(skill.description().strip());
        }
        return text.toString();
    }

    static String categoryText(WorkCategoryResponse category) {
        StringBuilder text = new StringBuilder(category.name());
        if (category.description() != null && !category.description().isBlank()) {
            text.append(". ").append(category.description().strip());
        }
        if (category.phase() != null) {
            text.append(" (").append(words(category.phase().name())).append(')');
        }
        return text.toString();
    }

    /** {@code PROGRAMMING_LANGUAGE} → "programming language". */
    private static String words(String enumName) {
        return enumName.toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static String fingerprint(List<SkillCatalogEntry> skills, List<WorkCategoryResponse> categories) {
        StringBuilder text = new StringBuilder();
        skills.forEach(s -> text.append(s.id()).append('|').append(skillText(s)).append('\n'));
        text.append("--\n");
        categories.forEach(c -> text.append(c.id()).append('|').append(categoryText(c)).append('\n'));
        return sha256(text.toString());
    }

    static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(text.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private static float[][] vectors(List<float[]> raw) {
        float[][] result = new float[raw.size()][];
        for (int i = 0; i < raw.size(); i++) {
            result[i] = normalize(Objects.requireNonNull(raw.get(i)));
        }
        return result;
    }

    private static float[] normalize(float[] vector) {
        double sum = 0;
        for (float v : vector) {
            sum += (double) v * v;
        }
        double norm = Math.sqrt(sum);
        if (norm == 0) {
            return vector;
        }
        float[] result = new float[vector.length];
        for (int i = 0; i < vector.length; i++) {
            result[i] = (float) (vector[i] / norm);
        }
        return result;
    }

    private static double dot(float[] a, float[] b) {
        double sum = 0;
        int length = Math.min(a.length, b.length);
        for (int i = 0; i < length; i++) {
            sum += (double) a[i] * b[i];
        }
        return sum;
    }
}
