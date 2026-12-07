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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Tìm đoạn trong bài bảng tin cho trợ lý hỏi đáp.
 * <p>
 * Khác tài liệu chính sách ({@link PolicyIndex}): mỗi người được xem một tập bài khác nhau và bài đổi bất cứ lúc nào, nên
 * KHÔNG giữ chỉ mục chung. Mỗi câu hỏi lấy bài từ module announcement (đã lọc theo quyền của người hỏi) rồi mới tìm.
 * Chỉ vector được giữ lại để khỏi tính lại; nó chỉ được đọc cho bài vừa lấy về, và tính lại khi nội dung bài đổi.
 * <p>
 * Cách hiểu câu hỏi (xin danh sách, thời gian, từ đồng nghĩa) ở {@link NewsQuery}.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AnnouncementIndex {

    static final String FILE = "announcement";
    static final String SECTION_PREFIX = "Bảng tin › ";
    static final int MAX_POSTS = 200;
    static final int LATEST_FOR_OVERVIEW = 5;
    static final int MAX_LISTED = 10;
    private static final int RRF_K = 60;

    /** Một đoạn bài đăng; {@code chunk.id} chỉ có nghĩa trong một câu hỏi. */
    public record NewsChunk(PolicyChunk chunk, UUID announcementId, LocalDate publishedOn, String category) {
    }

    /**
     * @param chunks     đoạn đưa cho mô hình
     * @param listing    kết quả là danh sách bài (không tìm theo chủ đề)
     * @param incomplete còn bài khớp mà danh sách không chứa hết
     * @param boardOnly  câu hỏi chỉ về bảng tin, không cần đoạn chính sách
     */
    public record NewsResult(List<NewsChunk> chunks, boolean listing, boolean incomplete, boolean boardOnly) {

        static final NewsResult NONE = new NewsResult(List.of(), false, false, false);
    }

    private record Cached(List<String> texts, String model, List<float[]> vectors) {
    }

    private final AnnouncementService announcementService;
    private final EmbeddingGateway embeddings;
    private final PolicyQaProperties properties;
    private final Clock clock;
    private final Map<UUID, Cached> cache = new ConcurrentHashMap<>();

    /**
     * Tìm theo chủ đề thì chỉ trả đoạn tự nó đủ liên quan (có thể rỗng). Hỏi xin danh sách, hoặc hỏi trợ lý làm được gì,
     * thì trả đoạn đầu của các bài mới nhất.
     *
     * @param question    câu người dùng vừa gõ
     * @param searchText  văn bản để tìm (câu hỏi nối tiếp có ghép câu trước)
     * @param queryVector vector của {@code searchText}, null thì chỉ tìm theo từ khóa
     */
    public NewsResult search(String question, String searchText, float[] queryVector) {
        Instant since = clock.instant().atZone(clock.getZone())
                .minusMonths(properties.announcementMonths()).toInstant();
        List<SearchableAnnouncement> posts = announcementService.searchableForCurrentUser(since, MAX_POSTS);
        if (posts.isEmpty()) {
            return NewsResult.NONE;
        }
        NewsQuery query = NewsQuery.of(question, searchText, LocalDate.now(clock));
        if (query.asksForOverview()) {
            List<NewsChunk> latest = firstChunks(newestFirst(posts), LATEST_FOR_OVERVIEW);
            return new NewsResult(latest, true, false, query.namesBoard());
        }
        if (query.asksForList()) {
            return list(posts, query);
        }
        List<NewsChunk> all = new ArrayList<>();
        for (int i = 0; i < posts.size(); i++) {
            all.addAll(chunksOf(posts.get(i), i + 1));
        }
        if (all.isEmpty()) {
            return NewsResult.NONE;
        }
        List<PolicyChunk> searchable = searchable(posts, all);
        List<float[]> vectors = queryVector == null ? null : vectorsOf(posts, all, searchable);
        return new NewsResult(rank(all, searchable, query, queryVector, vectors), false, false, false);
    }

    private NewsResult list(List<SearchableAnnouncement> posts, NewsQuery query) {
        List<SearchableAnnouncement> matching = posts;
        List<SearchableAnnouncement> ofCategory = posts.stream()
                .filter(p -> query.mentions(p.category()) || query.mentions(p.categoryEn())).toList();
        if (!ofCategory.isEmpty()) {
            matching = ofCategory;
        }
        matching = newestFirst(matching.stream().filter(p -> inPeriod(p, query)).toList());
        return new NewsResult(firstChunks(matching, MAX_LISTED), true, matching.size() > MAX_LISTED, true);
    }

    private static List<SearchableAnnouncement> newestFirst(List<SearchableAnnouncement> posts) {
        return posts.stream().sorted(Comparator.comparing(SearchableAnnouncement::publishedAt).reversed()).toList();
    }

    private List<NewsChunk> firstChunks(List<SearchableAnnouncement> posts, int limit) {
        List<NewsChunk> result = new ArrayList<>();
        for (int i = 0; i < posts.size() && i < limit; i++) {
            chunksOf(posts.get(i), i + 1).stream().findFirst().ifPresent(result::add);
        }
        return result;
    }

    /** Bài thuộc kỳ được hỏi khi đăng trong kỳ đó, hoặc trong bài có nhắc tới kỳ đó. */
    private boolean inPeriod(SearchableAnnouncement post, NewsQuery query) {
        if (query.year() == null && query.month() == null) {
            return true;
        }
        LocalDate published = publishedOn(post);
        String text = TextNormalizer.fold(post.title() + "\n" + post.content());
        if (query.month() != null) {
            Pattern mentioned = Pattern.compile("(?<![0-9])[0-9]{1,2}/0?" + query.month() + "(?![0-9])|thang 0?"
                    + query.month() + "(?![0-9])");
            boolean month = published.getMonthValue() == query.month() || mentioned.matcher(text).find();
            if (!month) {
                return false;
            }
        }
        return query.year() == null || published.getYear() == query.year() || text.contains(String.valueOf(query.year()));
    }

    private LocalDate publishedOn(SearchableAnnouncement post) {
        return LocalDate.ofInstant(post.publishedAt(), clock.getZone());
    }

    private List<NewsChunk> chunksOf(SearchableAnnouncement post, int number) {
        List<String> pieces = PolicyDocumentLoader.split(post.content().replace("\r\n", "\n"),
                properties.maxChunkChars());
        List<NewsChunk> chunks = new ArrayList<>();
        for (int i = 0; i < pieces.size(); i++) {
            // Không nhận khóa tham số từ bài đăng: giá trị tham số chỉ đi theo tài liệu chính sách
            PolicyChunk chunk = new PolicyChunk("news-" + number + "#" + (i + 1), FILE,
                    SECTION_PREFIX + post.title(), pieces.get(i), List.of());
            chunks.add(new NewsChunk(chunk, post.id(), publishedOn(post), post.category()));
        }
        return chunks;
    }

    /** Bản để tìm của mỗi đoạn: thêm loại bài và ngày đăng, không đổi đoạn đưa cho mô hình và hiển thị. */
    private List<PolicyChunk> searchable(List<SearchableAnnouncement> posts, List<NewsChunk> all) {
        Map<UUID, String> labels = new HashMap<>();
        for (SearchableAnnouncement post : posts) {
            LocalDate day = publishedOn(post);
            labels.put(post.id(), String.join(" ", orEmpty(post.category()), orEmpty(post.categoryEn()),
                    "đăng " + day.getDayOfMonth() + "/" + day.getMonthValue() + "/" + day.getYear()));
        }
        return all.stream().map(n -> new PolicyChunk(n.chunk().id(), FILE, n.chunk().section(),
                labels.get(n.announcementId()) + "\n" + n.chunk().text(), List.of())).toList();
    }

    private static String orEmpty(String value) {
        return value == null ? "" : value;
    }

    /** Vector của mọi đoạn theo đúng thứ tự trong {@code all}; null khi embedding lỗi (khi đó chỉ tìm theo từ khóa). */
    private List<float[]> vectorsOf(List<SearchableAnnouncement> posts, List<NewsChunk> all,
                                    List<PolicyChunk> searchable) {
        Map<UUID, List<String>> texts = new HashMap<>();
        for (int i = 0; i < all.size(); i++) {
            texts.computeIfAbsent(all.get(i).announcementId(), id -> new ArrayList<>())
                    .add(searchable.get(i).searchableText());
        }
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

    private List<NewsChunk> rank(List<NewsChunk> all, List<PolicyChunk> searchable, NewsQuery query,
                                 float[] queryVector, List<float[]> vectors) {
        KeywordIndex index = new KeywordIndex(searchable);
        // Tỷ lệ trùng chỉ tính trên từ chủ đề (cách gọi nào khớp nhất); năm, tháng chỉ dùng để xếp thứ tự
        Map<Integer, Double> coverage = new HashMap<>();
        Map<Integer, Double> scores = new HashMap<>();
        for (Set<String> topic : query.topics()) {
            for (KeywordIndex.Hit hit : index.search(topic)) {
                coverage.merge(hit.index(), hit.coverage(), Math::max);
            }
            Set<String> withTime = new LinkedHashSet<>(topic);
            withTime.addAll(query.timeTerms());
            for (KeywordIndex.Hit hit : index.search(withTime)) {
                scores.merge(hit.index(), hit.score(), Math::max);
            }
        }
        List<Integer> keywordOrder = scores.keySet().stream()
                .sorted(Comparator.comparingDouble((Integer i) -> scores.get(i)).reversed()
                        .thenComparing(Comparator.naturalOrder()))
                .toList();
        Map<Integer, Double> rrf = new HashMap<>();
        for (int rank = 0; rank < keywordOrder.size(); rank++) {
            rrf.merge(keywordOrder.get(rank), 1.0 / (RRF_K + rank + 1), Double::sum);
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
