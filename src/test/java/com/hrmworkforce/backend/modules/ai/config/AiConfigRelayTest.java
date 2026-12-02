package com.hrmworkforce.backend.modules.ai.config;

import com.hrmworkforce.backend.modules.ai.llm.ChatGateway;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.assertj.core.api.Assertions.assertThat;

// Gọi Gemini qua trạm trung chuyển: máy chủ giả đóng vai route /llm-proxy, kiểm tra đường dẫn và header nhận được.
class AiConfigRelayTest {

    private static final String REPLY = """
            {"candidates":[{"content":{"role":"model","parts":[{"text":"{\\"ok\\":true}"}]},"finishReason":"STOP"}],
             "usageMetadata":{"promptTokenCount":3,"candidatesTokenCount":2,"totalTokenCount":5},
             "modelVersion":"gemini-test","responseId":"relay-test"}
            """;

    private HttpServer server;
    private final List<Seen> seen = new CopyOnWriteArrayList<>();

    record Seen(String path, String secret, String apiKey) {
    }

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            seen.add(new Seen(exchange.getRequestURI().getPath(),
                    exchange.getRequestHeaders().getFirst("x-proxy-secret"),
                    exchange.getRequestHeaders().getFirst("x-goog-api-key")));
            byte[] body = REPLY.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private AiProperties properties(String baseUrl, String secret) {
        return new AiProperties("test-key", "gemini-test", List.of(), null, Duration.ofSeconds(5), null, null,
                baseUrl, secret);
    }

    @Test
    void chatCallGoesThroughRelayWithSecretAndApiKey() {
        String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/llm-proxy/";
        ChatGateway gateway = new AiConfig().chatGateway(properties(base, "relay-secret"), new MockEnvironment());

        ChatGateway.ChatReply reply = gateway.completeJson("Bạn là trợ lý.", "Xin chào");

        assertThat(reply.text()).contains("ok");
        assertThat(seen).hasSize(1);
        Seen request = seen.get(0);
        assertThat(request.path()).startsWith("/llm-proxy/v1beta/models/gemini-test");
        assertThat(request.secret()).isEqualTo("relay-secret");
        assertThat(request.apiKey()).isEqualTo("test-key");
    }

    @Test
    void relayWithoutSecretSendsNoSecretHeader() {
        String base = "http://127.0.0.1:" + server.getAddress().getPort() + "/llm-proxy";
        ChatGateway gateway = new AiConfig().chatGateway(properties(base, " "), new MockEnvironment());

        gateway.completeJson("Bạn là trợ lý.", "Xin chào");

        assertThat(seen).singleElement().satisfies(request -> {
            assertThat(request.path()).startsWith("/llm-proxy/v1beta/models/");
            assertThat(request.secret()).isNull();
        });
    }

    @Test
    void blankBaseUrlMeansCallingGoogleDirectly() {
        AiProperties direct = properties("  ", null);

        assertThat(direct.hasBaseUrl()).isFalse();
        assertThat(direct.proxySecret()).isEmpty();
        assertThat(properties("https://relay.example/llm-proxy//", "s").baseUrl())
                .isEqualTo("https://relay.example/llm-proxy");
    }
}
