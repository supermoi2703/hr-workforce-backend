package com.hrmworkforce.backend.modules.ai.llm;

/**
 * Cổng gọi mô hình trả lời. Các tính năng AI chỉ phụ thuộc giao diện này, không biết nhà cung cấp (Gemini, OpenAI...):
 * đổi nhà cung cấp = thêm bản cài đặt và đổi cấu hình. Test dùng bản giả, không gọi LLM thật (docs/04 quy tắc 5).
 */
public interface ChatGateway {

    /** Có thể gọi được không (đã có khóa API và đã bật). */
    boolean available();

    /**
     * Gửi hướng dẫn hệ thống và nội dung, yêu cầu mô hình trả về JSON.
     *
     * @throws com.hrmworkforce.backend.common.exception.BusinessException FEATURE_DISABLED nếu chưa cấu hình,
     *                                                                     AI_SERVICE_UNAVAILABLE nếu lỗi, hết giờ, hết hạn mức
     */
    ChatReply completeJson(String systemPrompt, String userPrompt);

    /** Tên mô hình đang dùng (để ghi log, không chứa bí mật). */
    String modelName();

    record ChatReply(String text, Integer inputTokens, Integer outputTokens) {
    }
}
