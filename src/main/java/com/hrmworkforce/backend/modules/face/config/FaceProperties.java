package com.hrmworkforce.backend.modules.face.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/*
 Cấu hình gọi face-service (app.ai.face.*), docs/04 mục 5.2 quy tắc 1.
 enabled=false (mặc định) → app vẫn chạy, mọi API khuôn mặt trả FEATURE_DISABLED.

 @param url         địa chỉ face-service, vd http://localhost:8000
 @param internalKey gửi kèm header X-Internal-Key; face-service từ chối request thiếu khóa
 @param timeout     thời gian chờ tối đa một lần gọi (service free trên cloud có thể đang ngủ)
 */
@ConfigurationProperties("app.ai.face")
public record FaceProperties(boolean enabled, String url, String internalKey, Duration timeout) {

    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(10);

    public FaceProperties {
        if (timeout == null) {
            timeout = DEFAULT_TIMEOUT;
        }
        if (enabled && (url == null || url.isBlank() || internalKey == null || internalKey.isBlank())) {
            throw new IllegalStateException("app.ai.face.url and app.ai.face.internal-key are required when enabled");
        }
    }
}
