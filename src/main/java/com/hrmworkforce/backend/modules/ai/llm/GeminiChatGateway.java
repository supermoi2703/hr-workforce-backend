package com.hrmworkforce.backend.modules.ai.llm;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;

import java.util.List;

/**
 * Gemini qua Spring AI, một mô hình. Lỗi của nhà cung cấp (mạng, hết hạn mức, từ chối, trả rỗng) đổi thành
 * {@link LlmFailure}; {@link FailoverChatGateway} quyết định thử lại / chuyển mô hình, hết đường mới thành
 * AI_SERVICE_UNAVAILABLE. Chi tiết chỉ ghi log (không ghi nội dung câu hỏi).
 */
@Slf4j
public class GeminiChatGateway implements ChatGateway {

    private final ChatModel chatModel;
    private final String modelName;

    public GeminiChatGateway(ChatModel chatModel, String modelName) {
        this.chatModel = chatModel;
        this.modelName = modelName;
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public ChatReply completeJson(String systemPrompt, String userPrompt) {
        try {
            ChatResponse response = chatModel.call(new Prompt(List.of(
                    new SystemMessage(systemPrompt), new UserMessage(userPrompt))));
            String text = response == null || response.getResult() == null
                    ? null : response.getResult().getOutput().getText();
            if (text == null || text.isBlank()) {
                throw new IllegalStateException("The model returned an empty answer");
            }
            var usage = response.getMetadata() == null ? null : response.getMetadata().getUsage();
            return new ChatReply(text,
                    usage == null ? null : usage.getPromptTokens(),
                    usage == null ? null : usage.getCompletionTokens());
        } catch (BusinessException e) {
            throw e;
        } catch (RuntimeException e) {
            // Chỉ ghi loại lỗi và thông điệp của nhà cung cấp, không ghi prompt
            log.warn("Gemini chat call failed (model {}): {}", modelName, describe(e));
            throw new LlmFailure("Gemini call failed", LlmFailure.looksTransient(e), e);
        }
    }

    /** Chuỗi nguyên nhân từ ngoài vào trong, ví dụ "RuntimeException: Failed ... <- ClientException: 404 NOT_FOUND ...". */
    static String describe(Throwable error) {
        StringBuilder out = new StringBuilder();
        int depth = 0;
        for (Throwable t = error; t != null && depth < 5; t = t.getCause(), depth++) {
            if (depth > 0) out.append(" <- ");
            out.append(t.getClass().getSimpleName()).append(": ").append(t.getMessage());
        }
        return out.toString();
    }

    @Override
    public String modelName() {
        return modelName;
    }
}
