package com.hrmworkforce.backend.modules.ai.policyqa;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.ai.llm.DisabledGateways;
import com.hrmworkforce.backend.modules.ai.llm.EmbeddingGateway;
import com.hrmworkforce.backend.modules.ai.policyqa.PolicyIndex.Mode;
import com.hrmworkforce.backend.modules.ai.policyqa.PolicyIndex.SearchResult;
import com.hrmworkforce.backend.support.FakeAiConfiguration.FakeEmbeddingGateway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Tìm đoạn trên tài liệu thật: từ khóa, vector, chế độ dự phòng, từ chối câu ngoài chính sách. */
class PolicyIndexTest {

    private final PolicyQaProperties properties =
            new PolicyQaProperties(true, null, 0.15, null, null, null, null, null, null, null);
    private final PolicyDocumentLoader loader = new PolicyDocumentLoader(properties);
    private FakeEmbeddingGateway embeddings;
    private MutableClock clock;

    @BeforeEach
    void setUp() {
        embeddings = new FakeEmbeddingGateway();
        clock = new MutableClock(Instant.parse("2026-11-17T08:00:00Z"));
    }

    private PolicyIndex index(EmbeddingGateway gateway) {
        return new PolicyIndex(loader, gateway, properties, clock);
    }

    @Test
    void aQuestionAboutRemoteWorkFindsTheRemoteWorkDocumentFirst() {
        PolicyIndex index = index(embeddings);
        index.rebuild();

        SearchResult result = index.search("Làm việc từ xa WFH tối đa mấy ngày mỗi tuần?");

        assertThat(index.mode()).isEqualTo(Mode.HYBRID);
        assertThat(result.relevant()).isTrue();
        assertThat(result.chunks()).hasSize(5);
        assertThat(result.chunks().get(0).chunk().file()).isEqualTo("remote-work.md");
    }

    @Test
    void aQuestionAboutAnnualLeaveFindsTheLeaveDocument() {
        PolicyIndex index = index(embeddings);
        index.rebuild();

        SearchResult result = index.search("Một năm được nghỉ phép năm bao nhiêu ngày");

        assertThat(result.relevant()).isTrue();
        assertThat(result.chunks()).anyMatch(c -> c.chunk().file().equals("leave.md"));
    }

    @Test
    void aQuestionUnrelatedToPolicyIsNotRelevant() {
        PolicyIndex index = index(embeddings);
        index.rebuild();

        assertThat(index.search("xyzzy quantum banana pudding").relevant()).isFalse();
    }

    @Test
    void whenEmbeddingFailsTheIndexFallsBackToKeywordsAndStillAnswers() {
        embeddings.failWith(new BusinessException(ErrorCode.AI_SERVICE_UNAVAILABLE));
        PolicyIndex index = index(embeddings);
        index.rebuild();

        SearchResult result = index.search("Làm việc từ xa WFH tối đa mấy ngày mỗi tuần?");

        assertThat(index.mode()).isEqualTo(Mode.KEYWORD_ONLY);
        assertThat(result.mode()).isEqualTo(Mode.KEYWORD_ONLY);
        assertThat(result.chunks().get(0).chunk().file()).isEqualTo("remote-work.md");
        assertThat(result.chunks().get(0).cosine()).isNaN();
    }

    @Test
    void aQuestionEmbeddingFailureOnlyDowngradesThatQuestion() {
        PolicyIndex index = index(embeddings);
        index.rebuild();
        embeddings.failWith(new BusinessException(ErrorCode.AI_SERVICE_UNAVAILABLE));

        SearchResult result = index.search("Làm việc từ xa WFH tối đa mấy ngày mỗi tuần?");

        assertThat(index.mode()).isEqualTo(Mode.HYBRID);
        assertThat(result.mode()).isEqualTo(Mode.KEYWORD_ONLY);
        assertThat(result.chunks()).isNotEmpty();
    }

    @Test
    void aDegradedIndexRetriesButNotMoreOftenThanTheConfiguredInterval() {
        embeddings.failWith(new BusinessException(ErrorCode.AI_SERVICE_UNAVAILABLE));
        PolicyIndex index = index(embeddings);
        index.rebuild();
        embeddings.reset();

        index.ensureReady();
        assertThat(index.mode()).isEqualTo(Mode.KEYWORD_ONLY); // chưa đủ 60 giây

        clock.advance(Duration.ofSeconds(61));
        index.ensureReady();
        assertThat(index.mode()).isEqualTo(Mode.HYBRID);
    }

    @Test
    void withoutAnEmbeddingProviderTheIndexRunsOnKeywordsWithoutRetrying() {
        PolicyIndex index = index(new DisabledGateways.Embedding());
        index.rebuild();

        assertThat(index.mode()).isEqualTo(Mode.KEYWORD_ONLY);
        assertThat(index.search("Làm việc từ xa WFH tối đa mấy ngày mỗi tuần?").relevant()).isTrue();
        assertThat(index.search("xyzzy quantum banana pudding").relevant()).isFalse();
    }

    @Test
    void anIndexThatWasNeverBuiltIsNotReady() {
        PolicyIndex index = index(embeddings);

        assertThat(index.mode()).isEqualTo(Mode.NOT_READY);
        assertThat(index.search("nghỉ phép").chunks()).isEmpty();
        assertThat(List.of(index.chunkCount(), index.documentCount())).containsExactly(0, 0);
    }

    /** Đồng hồ chỉnh tay để thử khoảng cách giữa hai lần lập lại chỉ mục. */
    static final class MutableClock extends Clock {
        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
