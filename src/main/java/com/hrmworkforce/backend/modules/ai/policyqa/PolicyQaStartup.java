package com.hrmworkforce.backend.modules.ai.policyqa;

import com.hrmworkforce.backend.modules.ai.llm.ChatGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Lập chỉ mục tài liệu sau khi app sẵn sàng (không chặn việc nhận request). Tính năng tắt hoặc chưa có khóa LLM thì
 * không làm gì, không tốn lệnh gọi nào. Lỗi chỉ ghi log: câu hỏi đầu tiên sẽ thử lại ({@link PolicyIndex#ensureReady}).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PolicyQaStartup {

    private final PolicyQaProperties properties;
    private final ChatGateway chat;
    private final PolicyIndex index;

    @EventListener(ApplicationReadyEvent.class)
    public void buildIndex() {
        if (!properties.enabled() || !chat.available()) {
            log.info("Policy assistant is off (enabled={}, llm available={})", properties.enabled(), chat.available());
            return;
        }
        try {
            index.rebuild();
        } catch (RuntimeException e) {
            log.warn("Could not build the policy index at startup: {}", e.getMessage());
        }
    }
}
