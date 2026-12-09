package com.hrmworkforce.backend.modules.project.ai;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cấu hình trợ lý phân bổ AI (workload bước 6, README module project mục 7.6). Khoá Gemini dùng chung
 * {@code app.ai.llm.*} của module {@code ai}.
 *
 * @param enabled               bật trợ lý (mặc định tắt; cần thêm khoá Gemini mới chạy được)
 * @param ratePerUserPerMinute  số lần gọi AI mỗi người mỗi phút
 * @param ratePerMinuteTotal    số lần gọi AI mỗi phút của cả hệ thống, chung cho mọi PM (đặt dưới hạn mức nhà cung cấp).
 *                              Mặc định 15 hợp gói miễn phí (khoảng 15 lần / phút mỗi mô hình, có mô hình dự phòng);
 *                              khoá trả phí thì đặt 60 trở lên. Không ảnh hưởng hỏi đáp chính sách (bộ đếm riêng)
 * @param profileCacheHours     giữ kết quả đoán kỹ năng cho cùng nội dung task bao lâu (giờ)
 * @param profileCacheSize      số kết quả đoán kỹ năng giữ tối đa
 * @param skillCandidates       số kỹ năng gần nghĩa nhất đưa cho LLM chọn
 * @param minSkillCosine        độ giống tối thiểu để coi một kỹ năng là liên quan (embedding)
 * @param minCategoryCosine     độ giống tối thiểu để coi một nhóm công việc là liên quan (embedding)
 * @param indexRetryAfterSeconds đang ở chế độ chỉ từ khoá thì thử lập lại chỉ mục vector sau bao nhiêu giây
 * @param minSkillMatchCosine   độ giống tối thiểu khi đổi một cụm chữ ngắn của trợ lý ("Postgres") sang một kỹ năng
 *                              của danh mục; cao hơn {@code minSkillCosine} vì cụm 1–2 từ không có ngữ cảnh. Đo với
 *                              gemini-embedding-001 (09/12): khớp đúng ≥ 0,73, khớp sai ("COBOL" → Linux) ≤ 0,64
 * @param minTextCosine         chữ của việc mà mọi mục trong danh mục đều dưới mức này (và không trùng từ nào) thì
 *                              coi là vô nghĩa với danh mục: không gọi LLM. Đo 09/12: "asdf qwe" ≤ 0,60, tiêu đề
 *                              thật ≥ 0,637
 */
@ConfigurationProperties("app.ai.allocation-assistant")
public record AllocationAiProperties(boolean enabled, Integer ratePerUserPerMinute, Integer ratePerMinuteTotal,
                                     Integer profileCacheHours, Integer profileCacheSize, Integer skillCandidates,
                                     Double minSkillCosine, Double minCategoryCosine, Integer indexRetryAfterSeconds,
                                     Double minSkillMatchCosine, Double minTextCosine) {

    public AllocationAiProperties {
        ratePerUserPerMinute = positiveOr(ratePerUserPerMinute, 5);
        ratePerMinuteTotal = positiveOr(ratePerMinuteTotal, 15);
        profileCacheHours = positiveOr(profileCacheHours, 24);
        profileCacheSize = positiveOr(profileCacheSize, 200);
        skillCandidates = positiveOr(skillCandidates, 12);
        minSkillCosine = minSkillCosine == null ? 0.6 : minSkillCosine;
        minCategoryCosine = minCategoryCosine == null ? 0.55 : minCategoryCosine;
        indexRetryAfterSeconds = indexRetryAfterSeconds == null || indexRetryAfterSeconds < 0 ? 60
                : indexRetryAfterSeconds;
        minSkillMatchCosine = minSkillMatchCosine == null ? 0.7 : minSkillMatchCosine;
        minTextCosine = minTextCosine == null ? 0.62 : minTextCosine;
    }

    private static int positiveOr(Integer value, int fallback) {
        return value == null || value <= 0 ? fallback : value;
    }
}
