package com.hrmworkforce.backend.modules.ai.policyqa;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TextNormalizerTest {

    @Test
    void abbreviationsInAQuestionAreExpandedAndCommonWordsDropped() {
        assertThat(TextNormalizer.queryTokens("nv đc nghỉ phép ko"))
                .containsExactly("nhan", "vien", "nghi", "phep");
        assertThat(TextNormalizer.queryTokens("WFH mấy ngày")).contains("wfh", "lam", "xa", "ngay");
    }

    @Test
    void askingForDaysOffWithoutTheKindOfLeaveAlsoSearchesForLeave() {
        assertThat(TextNormalizer.queryTokens("mỗi nhân viên được nghỉ bao nhiêu ngày")).contains("phep");
        assertThat(TextNormalizer.queryTokens("nghỉ ốm bao nhiêu ngày")).doesNotContain("phep");
        assertThat(TextNormalizer.queryTokens("nghỉ việc báo trước mấy ngày")).doesNotContain("phep");
    }

    @Test
    void documentTokensAreNotExpanded() {
        assertThat(TextNormalizer.tokens("OT và WFH")).containsExactly("ot", "wfh");
    }

    @Test
    void questionsAboutTheAssistantsScopeAreRecognised() {
        assertThat(TextNormalizer.asksForTopics("tôi có thể hỏi về những gì")).isTrue();
        assertThat(TextNormalizer.asksForTopics("Công ty có những chính sách nào?")).isTrue();
        assertThat(TextNormalizer.asksForTopics("What can I ask you?")).isTrue();
        assertThat(TextNormalizer.asksForTopics("mỗi người được nghỉ phép bao nhiêu ngày")).isFalse();
        assertThat(TextNormalizer.asksForTopics("hỏi giờ làm việc")).isFalse();
    }
}
