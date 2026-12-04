package com.hrmworkforce.backend.modules.face.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/*
 Cấu hình gọi face-service (app.ai.face.*), docs/04 mục 5.2 quy tắc 1.
 enabled=false (mặc định) → app vẫn chạy, mọi API khuôn mặt trả FEATURE_DISABLED.

 @param url             địa chỉ face-service chính, vd http://localhost:8000 hoặc URL Funnel của máy phụ
 @param fallbackUrl     địa chỉ dự phòng (Cloud Run), để trống nếu không có; cùng model và cùng khóa với bản chính
 @param internalKey     gửi kèm header X-Internal-Key; face-service từ chối request thiếu khóa
 @param timeout         thời gian chờ tối đa một lần gọi bản chính; ngắn để kịp chuyển sang dự phòng
 @param fallbackTimeout thời gian chờ bản dự phòng; dài vì Cloud Run có thể phải khởi động và nạp model
 */
@ConfigurationProperties("app.ai.face")
public record FaceProperties(boolean enabled, String url, String fallbackUrl, String internalKey, Duration timeout,
                             Duration fallbackTimeout) {

    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(10);
    public static final Duration DEFAULT_FALLBACK_TIMEOUT = Duration.ofSeconds(30);

    public FaceProperties {
        if (timeout == null) {
            timeout = DEFAULT_TIMEOUT;
        }
        if (fallbackTimeout == null) {
            fallbackTimeout = DEFAULT_FALLBACK_TIMEOUT;
        }
        if (fallbackUrl != null && fallbackUrl.isBlank()) {
            fallbackUrl = null;
        }
        if (enabled && (url == null || url.isBlank() || internalKey == null || internalKey.isBlank())) {
            throw new IllegalStateException("app.ai.face.url and app.ai.face.internal-key are required when enabled");
        }
    }
}
