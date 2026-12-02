package com.hrmworkforce.backend.modules.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

/*
 Cấu hình nhà cung cấp LLM dùng chung cho mọi tính năng AI (app.ai.llm.*), docs/04 mục 5.2 quy tắc 5.
 Chỉ nhà cung cấp, mô hình, khóa và giới hạn nằm ở đây; tính năng cụ thể (hỏi đáp chính sách...) có cấu hình riêng.

 @param apiKey          khóa Gemini. Lấy từ biến môi trường APP_AI_LLM_API_KEY hoặc GEMINI_API_KEY, không ghi vào file cấu hình.
                        Trống → không gọi LLM, tính năng AI trả FEATURE_DISABLED (app vẫn chạy)
 @param chatModel       mô hình trả lời
 @param fallbackChatModels mô hình dự phòng theo thứ tự (APP_AI_LLM_FALLBACK_CHAT_MODELS=a,b). Dùng khi mô hình chính quá tải
                        hoặc hết hạn mức; mỗi mô hình có hạn mức riêng
 @param embeddingModel  mô hình tính vector. Đổi mô hình thì chỉ mục vector được lập lại lúc khởi động
 @param timeout         thời gian chờ tối đa một lần gọi
 @param maxOutputTokens số token tối đa của một câu trả lời (giới hạn chi phí)
 @param thinkingBudget  ngân sách "suy nghĩ" của Gemini 2.5; 0 = tắt (nhanh hơn, rẻ hơn), null hoặc âm = mặc định của mô hình
 @param baseUrl         địa chỉ trạm trung chuyển thay cho Google (APP_AI_LLM_BASE_URL). Trống = gọi thẳng Google. Dùng khi máy
                        chủ ở vùng Gemini chặn (Render Singapore bị "User location is not supported"), vd
                        https://hrm-workforce-navi.vercel.app/llm-proxy
 @param proxySecret     khóa riêng gửi kèm header x-proxy-secret để trạm trung chuyển chỉ nhận lệnh của backend
                        (APP_AI_LLM_PROXY_SECRET, trùng LLM_PROXY_SECRET bên Vercel). Không ghi vào file cấu hình
*/
@ConfigurationProperties("app.ai.llm")
public record AiProperties(String apiKey, String chatModel, List<String> fallbackChatModels, String embeddingModel,
                           Duration timeout, Integer maxOutputTokens, Integer thinkingBudget, String baseUrl,
                           String proxySecret) {

    public static final String DEFAULT_CHAT_MODEL = "gemini-3.8-flash";
    public static final String DEFAULT_EMBEDDING_MODEL = "gemini-embedding-001";
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(12);
    public static final int DEFAULT_MAX_OUTPUT_TOKENS = 1024;

    public AiProperties {
        apiKey = apiKey == null ? "" : apiKey.trim();
        if (chatModel == null || chatModel.isBlank()) {
            chatModel = DEFAULT_CHAT_MODEL;
        }
        String primary = chatModel;
        fallbackChatModels = fallbackChatModels == null ? List.of() : fallbackChatModels.stream()
                .map(String::trim).filter(name -> !name.isEmpty() && !name.equals(primary)).distinct().toList();
        if (embeddingModel == null || embeddingModel.isBlank()) {
            embeddingModel = DEFAULT_EMBEDDING_MODEL;
        }
        if (timeout == null) {
            timeout = DEFAULT_TIMEOUT;
        }
        if (maxOutputTokens == null || maxOutputTokens <= 0) {
            maxOutputTokens = DEFAULT_MAX_OUTPUT_TOKENS;
        }
        if (thinkingBudget == null) {
            thinkingBudget = 0;
        }
        baseUrl = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        proxySecret = proxySecret == null ? "" : proxySecret.trim();
    }

    public boolean hasApiKey() {
        return !apiKey.isEmpty();
    }

    public boolean hasBaseUrl() {
        return !baseUrl.isEmpty();
    }
}
