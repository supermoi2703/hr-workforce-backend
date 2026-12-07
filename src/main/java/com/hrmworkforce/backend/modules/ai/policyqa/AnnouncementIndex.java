package com.hrmworkforce.backend.modules.ai.policyqa;

import com.hrmworkforce.backend.modules.ai.llm.EmbeddingGateway;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.SearchableAnnouncement;
import com.hrmworkforce.backend.modules.announcement.service.AnnouncementService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Tìm đoạn trong bài bảng tin cho trợ lý hỏi đáp.
 * <p>
 * Khác tài liệu chính sách ({@link PolicyIndex}): mỗi người được xem một tập bài khác nhau và bài đổi bất cứ lúc nào, nên
 * KHÔNG giữ chỉ mục chung. Mỗi câu hỏi lấy bài từ module announcement (đã lọc theo quyền của người hỏi) rồi mới tìm.
 * Chỉ vector được giữ lại để khỏi tính lại; nó chỉ được đọc cho bài vừa lấy về, và tính lại khi nội dung bài đổi.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AnnouncementIndex {

    static final String FILE = "announcement";
    static final String SECTION_PREFIX = "Bảng tin › ";
    static final int MAX_POSTS = 200;
    static final int LATEST_FOR_NEWS = 5;
    private static final int RRF_K = 60;

    /** Một đoạn bài đăng; {@code chunk.id} chỉ có nghĩa trong một câu hỏi. */
    public record NewsChunk(PolicyChunk chunk, UUID announcementId, LocalDate publishedOn) {
    }

    private record Cached(List<String> texts, String model, List<float[]> vectors) {
    }

    private final AnnouncementService announcementService;
    private final EmbeddingGateway embeddings;
    private final PolicyQaProperties properties;
    private final Clock clock;
    private final Map<UUID, Cached> cache = new ConcurrentHashMap<>();

    /**
     * Các đoạn bài đăng liên quan nhất, chỉ gồm đoạn tự nó đủ liên quan (có thể rỗng). Hỏi xin tin mới thì trả đoạn đầu
     * của vài bài đăng gần nhất.
     *
     * @param question    câu người dùng vừa gõ
     * @param searchText  văn bản để tìm (câu hỏi nối tiếp có ghép câu trước)
     * @param queryVector vector của {@code searchText}, null thì chỉ tìm theo từ khóa
     */
    public List<NewsChunk> search(String question, String searchText, float[] queryVector) {
        Instant since = clock.instant().atZone(clock.getZone())
                .minusMonths(properties.announcementMonths()).toInstant();
        List<SearchableAnnouncement> posts = announcementService.searchableForCurrentUser(since, MAX_POSTS);
        if (posts.isEmpty()) {
            return List.of();
        }
        if (TextNormalizer.asksForNews(question)) {
            return latest(posts);
        }
        List<NewsChunk> all = new ArrayList<>();
        for (int i = 0; i < posts.size(); i++) {
            all.addAll(chunksOf(posts.get(i), i + 1));
        }
        if (all.isEmpty()) {
            return List.of();
        }
        List<float[]> vectors = queryVector == null ? null : vectorsOf(posts, all);
        return rank(all, searchText, queryVector, vectors);
    }

    private List<NewsChunk> latest(List<SearchableAnnouncement> posts) {
        List<SearchableAnnouncement> newest = posts.stream()
                .sorted(Comparator.comparing(SearchableAnnouncement::publishedAt).reversed())
                .limit(LATEST_FOR_NEWS)
                .toList();
        List<NewsChunk> result = new ArrayList<>();
        for (int i = 0; i < newest.size(); i++) {
            chunksOf(newest.get(i), i + 1).stream().findFirst().ifPresent(result::add);
        }
        return result;
    }

    private List<NewsChunk> chunksOf(SearchableAnnouncement post, int number) {
        LocalDate publishedOn = LocalDate.ofInstant(post.publishedAt(), clock.getZone());
        List<String> pieces = PolicyDocumentLoader.split(post.content().replace("\r\n", "\n"),
                properties.maxChunkChars());
        List<NewsChunk> chunks = new ArrayList<>();
        for (int i = 0; i < pieces.size(); i++) {
            // Không nhận khóa tham số từ bài đăng: giá trị tham số chỉ đi theo tài liệu chính sách
            PolicyChunk chunk = new PolicyChunk("news-" + number + "#" + (i + 1), FILE,
                    SECTION_PREFIX + post.title(), pieces.get(i), List.of());
            chunks.add(new NewsChunk(chunk, post.id(), publishedOn));
        }
        return chunks;
    }

    /** Vector của mọi đoạn theo đúng thứ tự trong {@code all}; null khi embedding lỗi (khi đó chỉ tìm theo từ khóa). */
    private List<float[]> vectorsOf(List<SearchableAnnouncement> posts, List<NewsChunk> all) {
        Map<UUID, List<String>> texts = new HashMap<>();
        all.forEach(n -> texts.computeIfAbsent(n.announcementId(), id -> new ArrayList<>())
                .add(n.chunk().searchableText()));
        String model = embeddings.modelName();
        List<UUID> stale = posts.stream().map(SearchableAnnouncement::id)
                .filter(texts::containsKey)
                .filter(id -> {
                    Cached cached = cache.get(id);
                    return cached == null || !cached.model().equals(model) || !cached.texts().equals(texts.get(id));
                })
                .toList();
        if (!stale.isEmpty()) {
            try {
                List<float[]> raw = embeddings.embed(stale.stream().flatMap(id -> texts.get(id).stream()).toList());
                int next = 0;
                for (UUID id : stale) {
                    List<float[]> vectors = new ArrayList<>();
                    for (int i = 0; i < texts.get(id).size(); i++) {
                        vectors.add(PolicyIndex.normalize(raw.get(next++)));
                    }
                    cache.put(id, new Cached(List.copyOf(texts.get(id)), model, vectors));
                }
            } catch (RuntimeException e) {
                log.warn("Embedding of the announcements failed, using keyword search for this one: {}",
                        e.getMessage());
                return null;
            }
        }
        List<float[]> result = new ArrayList<>(all.size());
        Map<UUID, Integer> position = new HashMap<>();
        for (NewsChunk news : all) {
            int i = position.merge(news.announcementId(), 1, Integer::sum) - 1;
            result.add(cache.get(news.announcementId()).vectors().get(i));
        }
        return result;
    }

    private List<NewsChunk> rank(List<NewsChunk> all, String query, float[] queryVector, List<float[]> vectors) {
        List<KeywordIndex.Hit> hits = new KeywordIndex(all.stream().map(NewsChunk::chunk).toList()).search(query);
        Map<Integer, Double> coverage = new HashMap<>();
        Map<Integer, Double> rrf = new HashMap<>();
        for (int rank = 0; rank < hits.size(); rank++) {
            coverage.put(hits.get(rank).index(), hits.get(rank).coverage());
            rrf.merge(hits.get(rank).index(), 1.0 / (RRF_K + rank + 1), Double::sum);
        }
        Map<Integer, Double> cosines = new HashMap<>();
        if (vectors != null) {
            for (int i = 0; i < all.size(); i++) {
                cosines.put(i, PolicyIndex.dot(queryVector, vectors.get(i)));
            }
            List<Integer> order = new ArrayList<>(cosines.keySet());
            order.sort(Comparator.comparingDouble((Integer i) -> cosines.get(i)).reversed());
            for (int rank = 0; rank < order.size() && rank < 20; rank++) {
                rrf.merge(order.get(rank), 1.0 / (RRF_K + rank + 1), Double::sum);
            }
        }
        return rrf.keySet().stream()
                .filter(i -> vectors != null
                        ? cosines.get(i) >= properties.minCosine()
                        || coverage.getOrDefault(i, 0.0) >= PolicyIndex.STRONG_COVERAGE
                        : coverage.getOrDefault(i, 0.0) >= properties.minKeywordCoverage())
                // Bằng điểm thì giữ thứ tự bài (ghim trước, mới trước)
                .sorted(Comparator.comparingDouble((Integer i) -> rrf.get(i)).reversed()
                        .thenComparing(Comparator.naturalOrder()))
                .limit(properties.announcementTopK())
                .map(all::get)
                .toList();
    }
}
