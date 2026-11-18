package com.hrmworkforce.backend.modules.ai.llm;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.util.List;

/**
 * Gọi lần lượt các mô hình theo thứ tự ưu tiên. Mỗi mô hình có hạn mức và độ tải riêng nên một mô hình quá tải
 * (503, hết giờ) hay hết hạn mức ngày (429) không làm hỏng câu hỏi nếu mô hình kế tiếp còn chạy được.
 * <ul>
 *   <li>Lỗi tạm thời (503, hết giờ): thử lại cùng mô hình một lần sau một nhịp ngắn, rồi mới chuyển mô hình.</li>
 *   <li>Lỗi khác (429, 404, 403...): chuyển ngay mô hình kế tiếp, thử lại cũng vô ích.</li>
 *   <li>Có trần tổng thời gian: hết ngân sách thì dừng, không để người dùng chờ vô hạn.</li>
 * </ul>
 */
@Slf4j
public class FailoverChatGateway implements ChatGateway {

    private final List<ChatGateway> models;
    private final Duration budget;
    private final long retryDelayMillis;

    public FailoverChatGateway(List<ChatGateway> models, Duration budget, long retryDelayMillis) {
        if (models.isEmpty()) {
            throw new IllegalArgumentException("At least one chat model is required");
        }
        this.models = List.copyOf(models);
        this.budget = budget;
        this.retryDelayMillis = retryDelayMillis;
    }

    @Override
    public boolean available() {
        return models.get(0).available();
    }

    @Override
    public ChatReply completeJson(String systemPrompt, String userPrompt) {
        long deadline = System.nanoTime() + budget.toNanos();
        for (int i = 0; i < models.size(); i++) {
            ChatGateway model = models.get(i);
            for (int attempt = 1; attempt <= 2; attempt++) {
                try {
                    ChatReply reply = model.completeJson(systemPrompt, userPrompt);
                    if (i > 0 || attempt > 1) {
                        log.info("Chat answered by {} (model #{}, attempt {})", model.modelName(), i + 1, attempt);
                    }
                    return reply;
                } catch (LlmFailure failure) {
                    boolean retry = failure.isTransient() && attempt == 1 && System.nanoTime() < deadline;
                    long remainingMs = Duration.ofNanos(deadline - System.nanoTime()).toMillis();
                    log.warn("Chat model {} failed ({}), time budget left {} ms{}", model.modelName(),
                            failure.isTransient() ? "transient" : "not retryable", remainingMs,
                            retry ? ", retrying" : i + 1 < models.size() ? ", trying the next model" : ", no model left");
                    if (!retry) {
                        break;
                    }
                    pause();
                }
            }
            if (System.nanoTime() >= deadline) {
                log.warn("Chat time budget of {} exhausted", budget);
                break;
            }
        }
        throw new BusinessException(ErrorCode.AI_SERVICE_UNAVAILABLE);
    }

    private void pause() {
        try {
            Thread.sleep(retryDelayMillis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(ErrorCode.AI_SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public String modelName() {
        return models.get(0).modelName();
    }
}
