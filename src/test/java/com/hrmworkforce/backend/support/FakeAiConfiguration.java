package com.hrmworkforce.backend.support;

import com.hrmworkforce.backend.modules.ai.llm.ChatGateway;
import com.hrmworkforce.backend.modules.ai.llm.EmbeddingGateway;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Cổng LLM giả cho test tích hợp (docs/04 quy tắc 5: test trong CI không gọi LLM thật). Đặt trong lớp cha
 * {@link AbstractIntegrationTest} để mọi test dùng chung một context.
 */
@TestConfiguration
public class FakeAiConfiguration {

    @Bean
    @Primary
    public FakeChatGateway fakeChatGateway() {
        return new FakeChatGateway();
    }

    @Bean
    @Primary
    public FakeEmbeddingGateway fakeEmbeddingGateway() {
        return new FakeEmbeddingGateway();
    }

    /** Ghi lại các lời gọi; mặc định trả lời dựa vào đoạn đầu tiên trong prompt. Gọi {@link #reset()} sau mỗi test. */
    public static class FakeChatGateway implements ChatGateway {

        private static final Pattern FIRST_EXCERPT = Pattern.compile("\\[([a-z0-9-]+#\\d+)]");

        private final List<String> systemPrompts = new ArrayList<>();
        private final List<String> userPrompts = new ArrayList<>();
        private Function<String, String> responder = FakeChatGateway::answerFromFirstExcerpt;
        private RuntimeException failure;

        public synchronized void respondWith(Function<String, String> responder) {
            this.responder = responder;
        }

        public synchronized void failWith(RuntimeException failure) {
            this.failure = failure;
        }

        public synchronized void reset() {
            systemPrompts.clear();
            userPrompts.clear();
            responder = FakeChatGateway::answerFromFirstExcerpt;
            failure = null;
        }

        public synchronized int calls() {
            return userPrompts.size();
        }

        public synchronized String lastUserPrompt() {
            return userPrompts.get(userPrompts.size() - 1);
        }

        public synchronized String lastSystemPrompt() {
            return systemPrompts.get(systemPrompts.size() - 1);
        }

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public synchronized ChatReply completeJson(String systemPrompt, String userPrompt) {
            systemPrompts.add(systemPrompt);
            userPrompts.add(userPrompt);
            if (failure != null) {
                throw failure;
            }
            return new ChatReply(responder.apply(userPrompt), 100, 20);
        }

        @Override
        public String modelName() {
            return "fake-chat";
        }

        public static String answerFromFirstExcerpt(String userPrompt) {
            Matcher matcher = FIRST_EXCERPT.matcher(userPrompt);
            String id = matcher.find() ? matcher.group(1) : "none";
            return "{\"answered\":true,\"answer\":\"Fake answer\",\"sourceIds\":[\"" + id + "\"]}";
        }
    }

    /**
     * Vector theo túi từ băm vào 4096 chiều: hai văn bản chung nhiều từ thì gần nhau. Đủ để test luồng tìm đoạn mà
     * không gọi mạng; không mô phỏng ý nghĩa như embedding thật.
     */
    public static class FakeEmbeddingGateway implements EmbeddingGateway {

        private static final int DIMENSIONS = 4096;
        private volatile RuntimeException failure;

        public void failWith(RuntimeException failure) {
            this.failure = failure;
        }

        public void reset() {
            failure = null;
        }

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public String modelName() {
            return "fake-embedding";
        }

        @Override
        public List<float[]> embed(List<String> texts) {
            if (failure != null) {
                throw failure;
            }
            return texts.stream().map(FakeEmbeddingGateway::vector).toList();
        }

        static float[] vector(String text) {
            float[] vector = new float[DIMENSIONS];
            String folded = Normalizer.normalize(text.toLowerCase(Locale.ROOT).replace('đ', 'd'), Normalizer.Form.NFD)
                    .replaceAll("\\p{M}+", "");
            for (String token : folded.split("[^a-z0-9]+")) {
                if (token.length() >= 2) {
                    vector[Math.floorMod(token.hashCode(), DIMENSIONS)] += 1f;
                }
            }
            return vector;
        }
    }
}
