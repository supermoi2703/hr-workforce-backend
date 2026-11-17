package com.hrmworkforce.backend.modules.ai.llm;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;

import java.util.List;

/** Bản dùng khi chưa có khóa API: app vẫn chạy, mọi lời gọi trả FEATURE_DISABLED. */
public final class DisabledGateways {

    private DisabledGateways() {
    }

    public static final class Chat implements ChatGateway {
        @Override
        public boolean available() {
            return false;
        }

        @Override
        public ChatReply completeJson(String systemPrompt, String userPrompt) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED);
        }

        @Override
        public String modelName() {
            return "disabled";
        }
    }

    public static final class Embedding implements EmbeddingGateway {
        @Override
        public boolean available() {
            return false;
        }

        @Override
        public String modelName() {
            return "disabled";
        }

        @Override
        public List<float[]> embed(List<String> texts) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED);
        }
    }
}
