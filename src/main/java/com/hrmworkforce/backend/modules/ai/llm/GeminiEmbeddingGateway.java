package com.hrmworkforce.backend.modules.ai.llm;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.embedding.EmbeddingModel;

import java.util.ArrayList;
import java.util.List;

/** Embedding của Gemini qua Spring AI. Gọi theo lô nhỏ để không vượt giới hạn mỗi lần gọi. */
@Slf4j
public class GeminiEmbeddingGateway implements EmbeddingGateway {

    static final int BATCH_SIZE = 50;

    private final EmbeddingModel embeddingModel;
    private final String modelName;

    public GeminiEmbeddingGateway(EmbeddingModel embeddingModel, String modelName) {
        this.embeddingModel = embeddingModel;
        this.modelName = modelName;
    }

    @Override
    public boolean available() {
        return true;
    }

    @Override
    public String modelName() {
        return modelName;
    }

    @Override
    public List<float[]> embed(List<String> texts) {
        List<float[]> result = new ArrayList<>(texts.size());
        try {
            for (int from = 0; from < texts.size(); from += BATCH_SIZE) {
                List<String> batch = texts.subList(from, Math.min(texts.size(), from + BATCH_SIZE));
                List<float[]> vectors = embeddingModel.embed(batch);
                if (vectors == null || vectors.size() != batch.size()) {
                    throw new IllegalStateException("The model returned a wrong number of vectors");
                }
                result.addAll(vectors);
            }
            return result;
        } catch (RuntimeException e) {
            log.warn("Gemini embedding call failed: {}", GeminiChatGateway.describe(e));
            throw new BusinessException(ErrorCode.AI_SERVICE_UNAVAILABLE);
        }
    }
}
