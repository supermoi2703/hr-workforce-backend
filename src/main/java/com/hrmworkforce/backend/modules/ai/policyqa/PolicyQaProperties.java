package com.hrmworkforce.backend.modules.ai.policyqa;

import org.springframework.boot.context.properties.ConfigurationProperties;

/*
 Cấu hình trợ lý hỏi đáp chính sách (app.ai.policy-qa.*), docs/04 mục 5.2 quy tắc 1.
 enabled=false (mặc định) → API trả FEATURE_DISABLED, phần còn lại của app chạy bình thường.

 @param enabled                 bật tính năng. Bật mà chưa có khóa LLM thì API vẫn trả FEATURE_DISABLED
 @param topK                    số đoạn tìm được đưa cho LLM (chưa kể đoạn cùng mục kéo theo, xem PolicyIndex)
 @param minCosine               độ giống vector tối thiểu để coi là có đoạn liên quan (chế độ có embedding); chỉnh ở cổng đánh giá
 @param minKeywordCoverage      tỷ lệ từ của câu hỏi phải xuất hiện trong đoạn (chế độ chỉ từ khóa)
 @param maxQuestionLength       độ dài tối đa của câu hỏi
 @param maxHistoryTurns         số lượt hỏi đáp trước được nhớ
 @param maxChunkChars           độ dài tối đa mong muốn của một đoạn tài liệu
 @param ratePerUserPerMinute    số câu hỏi mỗi người mỗi phút
 @param ratePerMinuteTotal      số câu hỏi mỗi phút của cả hệ thống (đặt dưới hạn mức của nhà cung cấp)
 @param indexRetryAfterSeconds  thời gian tối thiểu giữa hai lần thử lập lại chỉ mục khi embedding đã lỗi
 @param announcementsEnabled    trả lời thêm từ bài bảng tin người hỏi được xem (mặc định bật)
 @param announcementMonths      chỉ đọc bài đăng trong chừng này tháng gần đây (bài đang ghim thì không tính tuổi)
 @param announcementTopK        số đoạn bảng tin tối đa đưa cho LLM
*/
@ConfigurationProperties("app.ai.policy-qa")
public record PolicyQaProperties(boolean enabled, Integer topK, Double minCosine, Double minKeywordCoverage,
                                 Integer maxQuestionLength, Integer maxHistoryTurns, Integer maxChunkChars,
                                 Integer ratePerUserPerMinute, Integer ratePerMinuteTotal,
                                 Integer indexRetryAfterSeconds, Boolean announcementsEnabled,
                                 Integer announcementMonths, Integer announcementTopK) {

    public PolicyQaProperties {
        topK = positive(topK, 8);
        minCosine = minCosine == null ? 0.55 : minCosine;
        minKeywordCoverage = minKeywordCoverage == null ? 0.5 : minKeywordCoverage;
        maxQuestionLength = positive(maxQuestionLength, 500);
        maxHistoryTurns = maxHistoryTurns == null || maxHistoryTurns < 0 ? 3 : maxHistoryTurns;
        maxChunkChars = positive(maxChunkChars, 1200);
        ratePerUserPerMinute = positive(ratePerUserPerMinute, 5);
        ratePerMinuteTotal = positive(ratePerMinuteTotal, 10);
        indexRetryAfterSeconds = positive(indexRetryAfterSeconds, 60);
        announcementsEnabled = announcementsEnabled == null || announcementsEnabled;
        announcementMonths = positive(announcementMonths, 24);
        announcementTopK = positive(announcementTopK, 3);
    }

    private static int positive(Integer value, int fallback) {
        return value == null || value <= 0 ? fallback : value;
    }
}
