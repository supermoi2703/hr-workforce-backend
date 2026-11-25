package com.hrmworkforce.backend.modules.project.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình trợ lý phân bổ AI (workload bước 6, README module project mục 7.6). Khoá Gemini dùng chung
 * {@code app.ai.llm.*} của module {@code ai}.
 *
 * @param enabled               bật trợ lý (mặc định tắt; cần thêm khoá Gemini mới chạy được)
 * @param ratePerUserPerMinute  số lần gọi AI mỗi người mỗi phút
 * @param ratePerMinuteTotal    số lần gọi AI mỗi phút của cả hệ thống (đặt dưới hạn mức nhà cung cấp)
 * @param profileCacheHours     giữ kết quả đoán kỹ năng cho cùng nội dung task bao lâu (giờ)
 * @param profileCacheSize      số kết quả đoán kỹ năng giữ tối đa
 * @param skillCandidates       số kỹ năng gần nghĩa nhất đưa cho LLM chọn
 * @param minSkillCosine        độ giống tối thiểu để coi một kỹ năng là liên quan (embedding)
 * @param minCategoryCosine     độ giống tối thiểu để coi một nhóm công việc là liên quan (embedding)
 * @param indexRetryAfterSeconds đang ở chế độ chỉ từ khoá thì thử lập lại chỉ mục vector sau bao nhiêu giây
 */
@ConfigurationProperties("app.ai.allocation-assistant")
public record AllocationAiProperties(boolean enabled, Integer ratePerUserPerMinute, Integer ratePerMinuteTotal,
                                     Integer profileCacheHours, Integer profileCacheSize, Integer skillCandidates,
                                     Double minSkillCosine, Double minCategoryCosine, Integer indexRetryAfterSeconds) {

    public AllocationAiProperties {
        ratePerUserPerMinute = positiveOr(ratePerUserPerMinute, 5);
        ratePerMinuteTotal = positiveOr(ratePerMinuteTotal, 10);
        profileCacheHours = positiveOr(profileCacheHours, 24);
        profileCacheSize = positiveOr(profileCacheSize, 200);
        skillCandidates = positiveOr(skillCandidates, 12);
        minSkillCosine = minSkillCosine == null ? 0.6 : minSkillCosine;
        minCategoryCosine = minCategoryCosine == null ? 0.55 : minCategoryCosine;
        indexRetryAfterSeconds = indexRetryAfterSeconds == null || indexRetryAfterSeconds < 0 ? 60
                : indexRetryAfterSeconds;
    }

    private static int positiveOr(Integer value, int fallback) {
        return value == null || value <= 0 ? fallback : value;
    }
}
