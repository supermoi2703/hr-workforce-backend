package com.hrmworkforce.backend.modules.ai.llm;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;

import java.io.InterruptedIOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FailoverChatGatewayTest {

    private static final LlmFailure OVERLOADED = new LlmFailure("503", true, null);
    private static final LlmFailure QUOTA = new LlmFailure("429", false, null);

    /** Mô hình giả: trả lần lượt các kết quả đã định, hết thì lặp lại kết quả cuối. */
    private static final class Scripted implements ChatGateway {
        private final String name;
        private final List<Object> results;
        final List<String> calls = new ArrayList<>();

        Scripted(String name, Object... results) {
            this.name = name;
            this.results = List.of(results);
        }

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public ChatReply completeJson(String systemPrompt, String userPrompt) {
            calls.add(name);
            Object next = results.get(Math.min(calls.size(), results.size()) - 1);
            if (next instanceof RuntimeException e) {
                throw e;
            }
            return new ChatReply((String) next, 1, 1);
        }

        @Override
        public String modelName() {
            return name;
        }
    }

    private static FailoverChatGateway gateway(Scripted... models) {
        return new FailoverChatGateway(List.of(models), Duration.ofSeconds(30), 1);
    }

    @Test
    void aSuccessfulFirstModelIsCalledOnce() {
        Scripted main = new Scripted("main", "ok");

        assertThat(gateway(main).completeJson("s", "u").text()).isEqualTo("ok");
        assertThat(main.calls).hasSize(1);
    }

    @Test
    void anOverloadedModelIsRetriedOnceAndThenSucceeds() {
        Scripted main = new Scripted("main", OVERLOADED, "ok");

        assertThat(gateway(main).completeJson("s", "u").text()).isEqualTo("ok");
        assertThat(main.calls).hasSize(2);
    }

    @Test
    void anOverloadedModelThatStaysOverloadedFallsBackToTheNextModel() {
        Scripted main = new Scripted("main", OVERLOADED);
        Scripted backup = new Scripted("backup", "from-backup");

        assertThat(gateway(main, backup).completeJson("s", "u").text()).isEqualTo("from-backup");
        assertThat(main.calls).hasSize(2);
        assertThat(backup.calls).hasSize(1);
    }

    @Test
    void anExhaustedQuotaMovesToTheNextModelWithoutRetrying() {
        Scripted main = new Scripted("main", QUOTA);
        Scripted backup = new Scripted("backup", "from-backup");

        assertThat(gateway(main, backup).completeJson("s", "u").text()).isEqualTo("from-backup");
        assertThat(main.calls).hasSize(1);
    }

    @Test
    void whenEveryModelFailsTheAssistantIsUnavailable() {
        Scripted main = new Scripted("main", QUOTA);
        Scripted backup = new Scripted("backup", OVERLOADED);

        assertThatThrownBy(() -> gateway(main, backup).completeJson("s", "u"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AI_SERVICE_UNAVAILABLE));
    }

    @Test
    void aBusinessExceptionIsNotSwallowedOrRetried() {
        Scripted main = new Scripted("main", new BusinessException(ErrorCode.FEATURE_DISABLED));
        Scripted backup = new Scripted("backup", "never");

        assertThatThrownBy(() -> gateway(main, backup).completeJson("s", "u"))
                .isInstanceOfSatisfying(BusinessException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.FEATURE_DISABLED));
        assertThat(backup.calls).isEmpty();
    }

    @Test
    void anExhaustedTimeBudgetStopsTheSearch() {
        Scripted main = new Scripted("main", OVERLOADED);
        Scripted backup = new Scripted("backup", "late");
        FailoverChatGateway noBudget = new FailoverChatGateway(List.of(main, backup), Duration.ZERO, 1);

        assertThatThrownBy(() -> noBudget.completeJson("s", "u")).isInstanceOf(BusinessException.class);
        assertThat(backup.calls).isEmpty();
        assertThat(main.calls).hasSize(1);
    }

    @Test
    void failuresAreClassifiedByTheirCause() {
        assertThat(LlmFailure.looksTransient(new RuntimeException("x", new InterruptedIOException("timeout")))).isTrue();
        assertThat(LlmFailure.looksTransient(new RuntimeException("503 This model is experiencing high demand"))).isTrue();
        assertThat(LlmFailure.looksTransient(new RuntimeException("429 quota exceeded"))).isFalse();
        assertThat(LlmFailure.looksTransient(new IllegalStateException("The model returned an empty answer"))).isFalse();
    }
}
