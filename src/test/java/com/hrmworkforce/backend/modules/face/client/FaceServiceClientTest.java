package com.hrmworkforce.backend.modules.face.client;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.face.config.FaceProperties;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

// Chuyển sang face-service dự phòng: dùng HttpServer của JDK làm hai bản face-service giả.
class FaceServiceClientTest {

    private static final byte[] IMAGE = {1, 2, 3};
    private static final String OK_BODY = "{\"model\":\"buffalo_l\",\"embedding\":[0.5,0.25],\"detScore\":0.9}";

    private final List<HttpServer> servers = new ArrayList<>();
    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-04T07:00:00Z"));

    @AfterEach
    void stopServers() {
        servers.forEach(server -> server.stop(0));
    }

    @Test
    void withoutFallbackCallsPrimaryOnly() throws IOException {
        Fake primary = fake(200, OK_BODY);

        FaceEmbedding face = client(primary.url(), null).embed(IMAGE);

        assertThat(face.embedding()).containsExactly(0.5f, 0.25f);
        assertThat(primary.hits.get()).isEqualTo(1);
    }

    @Test
    void primaryErrorUsesFallbackAndSkipsPrimaryDuringCooldown() throws IOException {
        Fake primary = fake(502, "bad gateway");
        Fake fallback = fake(200, OK_BODY);
        FaceServiceClient client = client(primary.url(), fallback.url());

        assertThat(client.embed(IMAGE).embedding()).containsExactly(0.5f, 0.25f);
        client.embed(IMAGE);
        assertThat(primary.hits.get()).isEqualTo(1);
        assertThat(fallback.hits.get()).isEqualTo(2);

        clock.advance(FaceServiceClient.PRIMARY_COOLDOWN.plusSeconds(1));
        primary.respond(200, OK_BODY);
        client.embed(IMAGE);
        assertThat(primary.hits.get()).isEqualTo(2);
        assertThat(fallback.hits.get()).isEqualTo(2);
    }

    @Test
    void unreachablePrimaryUsesFallback() throws IOException {
        Fake fallback = fake(200, OK_BODY);

        FaceEmbedding face = client(closedPortUrl(), fallback.url()).embed(IMAGE);

        assertThat(face.model()).isEqualTo("buffalo_l");
        assertThat(fallback.hits.get()).isEqualTo(1);
    }

    @Test
    void imageErrorIsFinalAndDoesNotCallFallback() throws IOException {
        Fake primary = fake(422, "{\"code\":\"NO_FACE\",\"message\":\"no face\"}");
        Fake fallback = fake(200, OK_BODY);

        assertThatThrownBy(() -> client(primary.url(), fallback.url()).embed(IMAGE))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FACE_NOT_DETECTED));
        assertThat(fallback.hits.get()).isZero();
    }

    @Test
    void bothDownIsServiceUnavailable() throws IOException {
        Fake fallback = fake(503, "starting");

        assertThatThrownBy(() -> client(closedPortUrl(), fallback.url()).embed(IMAGE))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FACE_SERVICE_UNAVAILABLE));
    }

    private FaceServiceClient client(String url, String fallbackUrl) {
        return new FaceServiceClient(new FaceProperties(true, url, fallbackUrl, "test-key", Duration.ofSeconds(2),
                Duration.ofSeconds(2)), clock);
    }

    private Fake fake(int status, String body) throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        Fake fake = new Fake(server);
        fake.respond(status, body);
        server.createContext("/v1/embeddings", exchange -> {
            fake.hits.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            byte[] bytes = fake.body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(fake.status, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        servers.add(server);
        return fake;
    }

    private static String closedPortUrl() throws IOException {
        try (ServerSocket socket = new ServerSocket(0)) {
            return "http://127.0.0.1:" + socket.getLocalPort();
        }
    }

    private static final class Fake {
        private final HttpServer server;
        private final AtomicInteger hits = new AtomicInteger();
        private volatile int status;
        private volatile String body;

        private Fake(HttpServer server) {
            this.server = server;
        }

        void respond(int status, String body) {
            this.status = status;
            this.body = body;
        }

        String url() {
            return "http://127.0.0.1:" + server.getAddress().getPort();
        }
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
