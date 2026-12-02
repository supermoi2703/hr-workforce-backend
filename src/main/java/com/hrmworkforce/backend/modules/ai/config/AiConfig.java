package com.hrmworkforce.backend.modules.ai.config;

import com.google.genai.Client;
import com.google.genai.types.HttpOptions;
import com.google.genai.types.HttpRetryOptions;
import com.hrmworkforce.backend.modules.ai.llm.ChatGateway;
import com.hrmworkforce.backend.modules.ai.llm.DisabledGateways;
import com.hrmworkforce.backend.modules.ai.llm.EmbeddingGateway;
import com.hrmworkforce.backend.modules.ai.llm.FailoverChatGateway;
import com.hrmworkforce.backend.modules.ai.llm.GeminiChatGateway;
import com.hrmworkforce.backend.modules.ai.llm.GeminiEmbeddingGateway;
import com.hrmworkforce.backend.modules.ai.policyqa.PolicyQaProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.ai.google.genai.embedding.GoogleGenAiEmbeddingConnectionDetails;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingModel;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingOptions;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.retry.RetryPolicy;
import org.springframework.core.retry.RetryTemplate;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Tạo cổng LLM. Không dùng starter của Spring AI: starter đòi khóa API ngay lúc khởi động, làm app và CI không có khóa
 * bị lỗi. Ở đây không có khóa thì dùng bản "tắt" và app chạy bình thường.
 * <p>
 * Muốn đổi nhà cung cấp: thêm cặp {@link ChatGateway} / {@link EmbeddingGateway} mới và chọn trong file này.
 */
@Slf4j
@Configuration
@EnableConfigurationProperties({AiProperties.class, PolicyQaProperties.class})
public class AiConfig {

    /** Biến môi trường phụ: ngoài APP_AI_LLM_API_KEY (tên chuẩn của Spring), cho phép dùng tên quen thuộc GEMINI_API_KEY. */
    static final String FALLBACK_KEY_VARIABLE = "GEMINI_API_KEY";

    /** Nghỉ ngắn trước khi thử lại một mô hình đang quá tải. */
    private static final long RETRY_DELAY_MILLIS = 800;

    // Header mang khóa riêng của trạm trung chuyển LLM, khớp route /llm-proxy bên frontend.
    static final String PROXY_SECRET_HEADER = "x-proxy-secret";

    @Bean
    public ChatGateway chatGateway(AiProperties properties, Environment environment) {
        String apiKey = apiKey(properties, environment);
        if (apiKey.isEmpty()) {
            log.info("No LLM API key configured: AI features are disabled");
            return new DisabledGateways.Chat();
        }
        Client client = client(properties, apiKey);
        List<ChatGateway> models = new ArrayList<>();
        models.add(geminiChat(client, properties, properties.chatModel()));
        properties.fallbackChatModels().forEach(name -> models.add(geminiChat(client, properties, name)));
        log.info("Chat models in order: {}", models.stream().map(ChatGateway::modelName).toList());
        if (properties.hasBaseUrl()) {
            // Chỉ ghi host, không ghi khóa
            log.info("LLM calls go through relay host {}", URI.create(properties.baseUrl()).getHost());
        }
        // Tổng thời gian chờ tối đa = 2 lần timeout của một lần gọi
        return new FailoverChatGateway(models, properties.timeout().multipliedBy(2), RETRY_DELAY_MILLIS);
    }

    private static ChatGateway geminiChat(Client client, AiProperties properties, String modelName) {
        GoogleGenAiChatOptions.Builder options = GoogleGenAiChatOptions.builder()
                .model(modelName)
                .temperature(0.1)
                .maxOutputTokens(properties.maxOutputTokens())
                .responseMimeType("application/json");
        if (properties.thinkingBudget() >= 0) {
            options.thinkingBudget(properties.thinkingBudget());
        }
        GoogleGenAiChatModel model = GoogleGenAiChatModel.builder()
                .genAiClient(client)
                .options(options.build())
                .retryTemplate(noRetry())
                .build();
        return new GeminiChatGateway(model, modelName);
    }

    @Bean
    public EmbeddingGateway embeddingGateway(AiProperties properties, Environment environment) {
        String apiKey = apiKey(properties, environment);
        if (apiKey.isEmpty()) {
            return new DisabledGateways.Embedding();
        }
        GoogleGenAiEmbeddingConnectionDetails connection = GoogleGenAiEmbeddingConnectionDetails.builder()
                .genAiClient(client(properties, apiKey))
                .build();
        GoogleGenAiTextEmbeddingOptions options = GoogleGenAiTextEmbeddingOptions.builder()
                .model(properties.embeddingModel())
                .build();
        return new GeminiEmbeddingGateway(
                new GoogleGenAiTextEmbeddingModel(connection, options, noRetry()), properties.embeddingModel());
    }

    private static String apiKey(AiProperties properties, Environment environment) {
        if (properties.hasApiKey()) {
            return properties.apiKey();
        }
        String fallback = environment.getProperty(FALLBACK_KEY_VARIABLE);
        return fallback == null ? "" : fallback.trim();
    }

    static Client client(AiProperties properties, String apiKey) {
        HttpOptions.Builder http = HttpOptions.builder()
                .timeout((int) properties.timeout().toMillis())
                .retryOptions(HttpRetryOptions.builder().attempts(1).build());
        // Gọi qua trạm trung chuyển (vd route Vercel ở Mỹ) khi Google chặn vùng của máy chủ. Khóa API vẫn đi trong
        // header x-goog-api-key như gọi thẳng; trạm chỉ chuyển tiếp.
        if (properties.hasBaseUrl()) {
            http.baseUrl(properties.baseUrl());
            if (!properties.proxySecret().isEmpty()) {
                http.headers(Map.of(PROXY_SECRET_HEADER, properties.proxySecret()));
            }
        }
        return Client.builder()
                .apiKey(apiKey)
                .httpOptions(http.build())
                .build();
    }

    /** Thử lại làm chậm câu trả lời và đốt hạn mức; lỗi thì báo ngay, người dùng bấm hỏi lại. */
    private static RetryTemplate noRetry() {
        return new RetryTemplate(RetryPolicy.withMaxRetries(0));
    }
}
