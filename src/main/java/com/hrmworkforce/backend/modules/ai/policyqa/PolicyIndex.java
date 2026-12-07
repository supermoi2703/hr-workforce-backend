package com.hrmworkforce.backend.modules.ai.policyqa;

import com.hrmworkforce.backend.modules.ai.llm.EmbeddingGateway;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Chỉ mục tìm đoạn tài liệu trong bộ nhớ: từ khóa (BM25) và vector (cosine), ghép bằng RRF.
 * <p>
 * Chế độ: HYBRID (có embedding), KEYWORD_ONLY (embedding chưa có hoặc lỗi: vẫn trả lời được, thử lập lại sau một
 * khoảng), NOT_READY (chưa nạp được tài liệu nào).
 * Vector chỉ nằm trong bộ nhớ và được tính lại mỗi lần khởi động (~150 đoạn, vài lần gọi theo lô), nên đổi mô hình
 * embedding không để lại vector cũ.
 * <p>
 * Đoạn danh mục ({@link PolicyDocumentLoader#CATALOG_FILE}) không tham gia xếp hạng; nó chỉ được đưa vào (đứng đầu)
 * khi câu hỏi hỏi về phạm vi của trợ lý ({@link TextNormalizer#asksForTopics}).
 */
@Slf4j
@Component
public class PolicyIndex {

    public enum Mode {NOT_READY, KEYWORD_ONLY, HYBRID}

    /** Một đoạn tìm được kèm điểm; cosine là NaN khi không có vector. */
    public record ScoredChunk(PolicyChunk chunk, double cosine, double keywordCoverage) {
    }

    /** Kết quả tìm: các đoạn tốt nhất và có đoạn nào đủ liên quan để trả lời hay không. */
    public record SearchResult(List<ScoredChunk> chunks, boolean relevant, Mode mode) {
    }

    private static final int RRF_K = 60;
    /** Phủ từ khóa rất cao thì coi là liên quan dù embedding không đồng ý (bắt đúng thuật ngữ, tên tham số). */
    static final double STRONG_COVERAGE = 0.8;
    /** Giới hạn tổng độ dài các đoạn đưa cho LLM khi kéo thêm đoạn cùng mục (khoảng 3.000 token tiếng Việt). */
    static final int MAX_CONTEXT_CHARS = 10000;

    private final PolicyDocumentLoader loader;
    private final EmbeddingGateway embeddings;
    private final PolicyQaProperties properties;
    private final Clock clock;

    private volatile Snapshot snapshot = new Snapshot(List.of(), null, null, Mode.NOT_READY, null);
    private volatile Instant lastAttempt = Instant.MIN;

    public PolicyIndex(PolicyDocumentLoader loader, EmbeddingGateway embeddings, PolicyQaProperties properties,
                       Clock clock) {
        this.loader = loader;
        this.embeddings = embeddings;
        this.properties = properties;
        this.clock = clock;
    }

    private record Snapshot(List<PolicyChunk> chunks, KeywordIndex keywords, float[][] vectors, Mode mode,
                            String embeddingModel) {
    }

    public synchronized void rebuild() {
        lastAttempt = clock.instant();
        List<PolicyChunk> chunks = loader.load();
        if (chunks.isEmpty()) {
            snapshot = new Snapshot(List.of(), null, null, Mode.NOT_READY, null);
            log.warn("No policy documents loaded: the policy assistant has nothing to answer from");
            return;
        }
        KeywordIndex keywords = new KeywordIndex(chunks);
        float[][] vectors = null;
        Mode mode = Mode.KEYWORD_ONLY;
        if (embeddings.available()) {
            try {
                List<float[]> raw = embeddings.embed(chunks.stream().map(PolicyChunk::searchableText).toList());
                vectors = new float[raw.size()][];
                for (int i = 0; i < raw.size(); i++) {
                    vectors[i] = normalize(raw.get(i));
                }
                mode = Mode.HYBRID;
            } catch (RuntimeException e) {
                log.warn("Embedding of the policy documents failed, using keyword search only: {}", e.getMessage());
            }
        }
        snapshot = new Snapshot(List.copyOf(chunks), keywords, vectors, mode,
                mode == Mode.HYBRID ? embeddings.modelName() : null);
        log.info("Policy index ready: {} chunks, mode {}", chunks.size(), mode);
    }

    /** Chưa sẵn sàng hoặc đang ở chế độ dự phòng: thử lập lại chỉ mục, tối đa một lần mỗi khoảng cấu hình. */
    public void ensureReady() {
        Snapshot current = snapshot;
        boolean degraded = current.mode() == Mode.NOT_READY
                || (current.mode() == Mode.KEYWORD_ONLY && embeddings.available());
        if (degraded && Duration.between(lastAttempt, clock.instant())
                .compareTo(Duration.ofSeconds(properties.indexRetryAfterSeconds())) >= 0) {
            rebuild();
        }
    }

    public Mode mode() {
        return snapshot.mode();
    }

    public int chunkCount() {
        return snapshot.chunks().size();
    }

    /** Số tài liệu thật, không tính đoạn danh mục tự sinh. */
    public int documentCount() {
        return (int) snapshot.chunks().stream().filter(c -> !isCatalog(c)).map(PolicyChunk::file).distinct().count();
    }

    public String embeddingModel() {
        return snapshot.embeddingModel();
    }

    /** Vector của câu hỏi (đã chuẩn hóa), dùng chung cho tài liệu và bảng tin; null khi không có hoặc lỗi. */
    public float[] embedQuery(String query) {
        if (!embeddings.available()) {
            return null;
        }
        try {
            return normalize(embeddings.embed(List.of(query)).get(0));
        } catch (RuntimeException e) {
            log.warn("Embedding of the question failed, using keyword search for this one: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Tìm các đoạn liên quan nhất tới câu hỏi. Embedding của câu hỏi lỗi thì lần này chỉ dùng từ khóa.
     */
    public SearchResult search(String query) {
        return search(query, snapshot.mode() == Mode.HYBRID ? embedQuery(query) : null);
    }

    /** Như {@link #search(String)} với vector câu hỏi tính sẵn bằng {@link #embedQuery}. */
    public SearchResult search(String query, float[] embedded) {
        Snapshot current = snapshot;
        if (current.mode() == Mode.NOT_READY) {
            return new SearchResult(List.of(), false, Mode.NOT_READY);
        }
        List<PolicyChunk> all = current.chunks();
        List<KeywordIndex.Hit> keywordHits = current.keywords().search(query).stream()
                .filter(hit -> !isCatalog(all.get(hit.index()))).toList();
        float[] queryVector = current.mode() == Mode.HYBRID ? embedded : null;

        int total = current.chunks().size();
        double[] cosines = new double[total];
        java.util.Arrays.fill(cosines, Double.NaN);
        List<Integer> vectorOrder = new ArrayList<>();
        if (queryVector != null) {
            for (int i = 0; i < total; i++) {
                cosines[i] = dot(queryVector, current.vectors()[i]);
                if (!isCatalog(all.get(i))) {
                    vectorOrder.add(i);
                }
            }
            vectorOrder.sort(Comparator.comparingDouble((Integer i) -> cosines[i]).reversed());
        }
        Map<Integer, Double> coverage = new HashMap<>();
        Map<Integer, Double> rrf = new HashMap<>();
        for (int rank = 0; rank < keywordHits.size(); rank++) {
            KeywordIndex.Hit hit = keywordHits.get(rank);
            coverage.put(hit.index(), hit.coverage());
            rrf.merge(hit.index(), 1.0 / (RRF_K + rank + 1), Double::sum);
        }
        for (int rank = 0; rank < vectorOrder.size() && rank < 20; rank++) {
            rrf.merge(vectorOrder.get(rank), 1.0 / (RRF_K + rank + 1), Double::sum);
        }

        List<Integer> ranked = new ArrayList<>(rrf.keySet());
        ranked.sort(Comparator.comparingDouble((Integer i) -> rrf.get(i)).reversed());
        boolean asksForTopics = TextNormalizer.asksForTopics(query);
        List<Integer> chosen = new ArrayList<>();
        if (asksForTopics) {
            for (int i = 0; i < total; i++) {
                if (isCatalog(all.get(i))) {
                    chosen.add(i);
                }
            }
        }
        chosen.addAll(withSiblings(all, ranked.subList(0, Math.min(properties.topK(), ranked.size()))));
        List<ScoredChunk> top = new ArrayList<>();
        for (int index : chosen) {
            top.add(new ScoredChunk(all.get(index), cosines[index], coverage.getOrDefault(index, 0.0)));
        }

        boolean relevant;
        if (queryVector != null) {
            double bestCosine = vectorOrder.isEmpty() ? 0 : cosines[vectorOrder.get(0)];
            double bestCoverage = keywordHits.isEmpty() ? 0 : keywordHits.stream()
                    .mapToDouble(KeywordIndex.Hit::coverage).max().orElse(0);
            relevant = bestCosine >= properties.minCosine() || bestCoverage >= STRONG_COVERAGE;
        } else {
            relevant = !keywordHits.isEmpty() && keywordHits.stream()
                    .mapToDouble(KeywordIndex.Hit::coverage).max().orElse(0) >= properties.minKeywordCoverage();
        }
        relevant |= asksForTopics;
        return new SearchResult(top, relevant, queryVector != null ? Mode.HYBRID : Mode.KEYWORD_ONLY);
    }

    /**
     * Các đoạn đã chọn, mỗi đoạn kèm ngay sau nó các đoạn khác cùng mục cấp 2 (một mục dài bị cắt thành nhiều đoạn,
     * vd hai nửa của "3. Công thức"), theo thứ tự trong tài liệu. Đoạn đã chọn luôn được giữ; đoạn kèm theo chỉ thêm
     * khi tổng độ dài còn dưới {@link #MAX_CONTEXT_CHARS}.
     */
    static List<Integer> withSiblings(List<PolicyChunk> all, List<Integer> picked) {
        Set<Integer> taken = new LinkedHashSet<>();
        int length = picked.stream().mapToInt(i -> all.get(i).text().length()).sum();
        for (int index : picked) {
            taken.add(index);
            PolicyChunk chunk = all.get(index);
            if (chunk.topSection().isEmpty()) {
                continue;
            }
            for (int other = 0; other < all.size(); other++) {
                PolicyChunk sibling = all.get(other);
                if (taken.contains(other) || picked.contains(other) || !sibling.file().equals(chunk.file())
                        || !sibling.topSection().equals(chunk.topSection())) {
                    continue;
                }
                if (length + sibling.text().length() > MAX_CONTEXT_CHARS) {
                    continue;
                }
                taken.add(other);
                length += sibling.text().length();
            }
        }
        return new ArrayList<>(taken);
    }

    private static boolean isCatalog(PolicyChunk chunk) {
        return PolicyDocumentLoader.CATALOG_FILE.equals(chunk.file());
    }

    static float[] normalize(float[] vector) {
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

    static double dot(float[] a, float[] b) {
        double sum = 0;
        int length = Math.min(a.length, b.length);
        for (int i = 0; i < length; i++) {
            sum += (double) a[i] * b[i];
        }
        return sum;
    }
}
