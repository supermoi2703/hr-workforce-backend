package com.hrmworkforce.backend.modules.face.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.face.config.FaceProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/*
 Gọi face-service (Python). Trình duyệt không bao giờ gọi thẳng service này (docs/05 mục 10.2).
 Ảnh gửi dạng multipart nhị phân (không base64), nhận về embedding + ảnh vuông WebP để lưu.
 Lỗi ảnh (không có mặt, nhiều mặt...) → BusinessException tương ứng; không gọi được → FACE_SERVICE_UNAVAILABLE.

 Có fallback-url thì bản chính lỗi (không kết nối được, quá giờ, trả lỗi khác 422) sẽ gọi sang bản dự phòng, và
 bỏ qua bản chính trong PRIMARY_COOLDOWN để các lần quét sau không phải chờ hết timeout của bản chính.
 Lỗi ảnh 422 là kết quả thật của ảnh nên không gọi lại bản dự phòng.
 */
@Slf4j
@Component
public class FaceServiceClient {

    static final Duration PRIMARY_COOLDOWN = Duration.ofSeconds(60);

    private static final Map<String, ErrorCode> IMAGE_ERRORS = Map.of(
            "NO_FACE", ErrorCode.FACE_NOT_DETECTED,
            "MULTIPLE_FACES", ErrorCode.FACE_MULTIPLE,
            "FACE_TOO_SMALL", ErrorCode.FACE_TOO_SMALL,
            "INVALID_IMAGE", ErrorCode.FACE_IMAGE_INVALID,
            "IMAGE_TOO_LARGE", ErrorCode.FACE_IMAGE_INVALID);

    private final FaceProperties properties;
    private final RestClient primary;
    private final RestClient fallback;
    private final Clock clock;
    private final AtomicReference<Instant> primaryDownUntil = new AtomicReference<>(Instant.MIN);

    @Autowired
    public FaceServiceClient(FaceProperties properties) {
        this(properties, Clock.systemUTC());
    }

    FaceServiceClient(FaceProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
        this.primary = client(properties.url() == null ? "http://localhost:8000" : properties.url(), properties.timeout());
        this.fallback = properties.fallbackUrl() == null ? null
                : client(properties.fallbackUrl(), properties.fallbackTimeout());
    }

    private RestClient client(String baseUrl, Duration timeout) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(timeout);
        requestFactory.setReadTimeout(timeout);
        // Spring Boot 4 tách RestClient.Builder sang starter riêng: tự dựng client, không cần thêm dependency.
        return RestClient.builder()
                .baseUrl(baseUrl)
                .requestFactory(requestFactory)
                .defaultHeader("X-Internal-Key", properties.internalKey() == null ? "" : properties.internalKey())
                .build();
    }

    public FaceEmbedding embed(byte[] image) {
        if (!properties.enabled()) {
            throw new BusinessException(ErrorCode.FEATURE_DISABLED);
        }
        if (fallback == null) {
            return call(primary, "primary", image);
        }
        if (clock.instant().isBefore(primaryDownUntil.get())) {
            return call(fallback, "fallback", image);
        }
        try {
            return call(primary, "primary", image);
        } catch (BusinessException ex) {
            if (ex.getErrorCode() != ErrorCode.FACE_SERVICE_UNAVAILABLE) {
                throw ex;
            }
            primaryDownUntil.set(clock.instant().plus(PRIMARY_COOLDOWN));
            log.warn("face-service primary failed, using fallback for the next {}s", PRIMARY_COOLDOWN.toSeconds());
            return call(fallback, "fallback", image);
        }
    }

    private FaceEmbedding call(RestClient client, String name, byte[] image) {
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("image", new ByteArrayResource(image) {
            @Override
            public String getFilename() {
                return "frame";
            }
        });
        try {
            EmbeddingResponse response = client.post()
                    .uri("/v1/embeddings?thumbnail=true")
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(body)
                    .retrieve()
                    .onStatus(status -> status.value() == 422, (request, resp) -> {
                        throw imageError(resp.getStatusCode(), new String(resp.getBody().readAllBytes()));
                    })
                    .body(EmbeddingResponse.class);
            if (response == null || response.embedding() == null) {
                throw new BusinessException(ErrorCode.FACE_SERVICE_UNAVAILABLE);
            }
            return response.toEmbedding();
        } catch (BusinessException ex) {
            throw ex;
        } catch (RestClientResponseException ex) {
            log.warn("face-service {} returned {}: {}", name, ex.getStatusCode(), ex.getResponseBodyAsString());
            throw new BusinessException(ErrorCode.FACE_SERVICE_UNAVAILABLE);
        } catch (RestClientException ex) {
            log.warn("face-service {} is not reachable: {}", name, ex.getMessage());
            throw new BusinessException(ErrorCode.FACE_SERVICE_UNAVAILABLE);
        }
    }

    private static BusinessException imageError(HttpStatusCode status, String body) {
        // Body dạng {"code": "NO_FACE", "message": "..."}; không cần parse JSON đầy đủ để lấy mã.
        for (Map.Entry<String, ErrorCode> entry : IMAGE_ERRORS.entrySet()) {
            if (body.contains("\"" + entry.getKey() + "\"")) {
                return new BusinessException(entry.getValue());
            }
        }
        log.warn("face-service returned {} with an unknown body: {}", status, body);
        return new BusinessException(ErrorCode.FACE_IMAGE_INVALID);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    record EmbeddingResponse(String model, List<Float> embedding, double detScore, String thumbnailWebp,
                             Map<String, Double> timingMs) {

        FaceEmbedding toEmbedding() {
            float[] vector = new float[embedding.size()];
            for (int i = 0; i < vector.length; i++) {
                vector[i] = embedding.get(i);
            }
            byte[] thumbnail = thumbnailWebp == null ? null : Base64.getDecoder().decode(thumbnailWebp);
            return new FaceEmbedding(model, vector, detScore, thumbnail, timingMs == null ? Map.of() : timingMs);
        }
    }
}
