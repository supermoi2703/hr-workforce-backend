package com.hrmworkforce.backend.infrastructure.storage;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/*
 Cấu hình kho object S3-compatible (app.storage.*): MinIO (hoặc RustFS) khi chạy local, Supabase Storage trên cloud.
 enabled=false (mặc định) → app vẫn khởi động bình thường, mọi thao tác file trả lỗi
 STORAGE_UNAVAILABLE. Nhờ vậy người không làm tới file không cần chạy kho file.

 @param endpoint              địa chỉ backend gọi tới kho (vd http://localhost:9000,
                              Supabase: https://<ref>.storage.supabase.co/storage/v1/s3)
 @param publicEndpoint        địa chỉ trình duyệt dùng để tải lên/tải về qua presigned URL. Bỏ trống = endpoint.
                              Khác nhau khi backend chạy trong Docker (gọi http://storage:9000) còn trình duyệt
                              ở ngoài (http://localhost:9000): chữ ký presigned gắn với host nên phải ký theo
                              host mà trình duyệt thấy.
 @param region                Supabase: region của project (vd ap-southeast-1); local: tùy ý (vd us-east-1)
 @param bucket                bucket private chứa toàn bộ file của hệ thống
 @param pathStyle             true cho MinIO/RustFS và Supabase (URL dạng endpoint/bucket/key)
 @param presignTtl            thời hạn của presigned URL
 @param createBucketIfMissing tự tạo bucket khi khởi động (chỉ bật ở local; Supabase tạo bucket trên dashboard)
 */
@ConfigurationProperties("app.storage")
public record StorageProperties(
        boolean enabled,
        String endpoint,
        String publicEndpoint,
        String region,
        String accessKey,
        String secretKey,
        String bucket,
        Boolean pathStyle,
        Duration presignTtl,
        boolean createBucketIfMissing) {

    public static final Duration DEFAULT_PRESIGN_TTL = Duration.ofMinutes(10);

    public StorageProperties {
        if (pathStyle == null) {
            pathStyle = true;
        }
        if (presignTtl == null) {
            presignTtl = DEFAULT_PRESIGN_TTL;
        }
        if (presignTtl.isNegative() || presignTtl.isZero()) {
            throw new IllegalStateException("app.storage.presign-ttl must be a positive duration");
        }
        if (enabled) {
            requireText(endpoint, "app.storage.endpoint");
            requireText(region, "app.storage.region");
            requireText(accessKey, "app.storage.access-key");
            requireText(secretKey, "app.storage.secret-key");
            requireText(bucket, "app.storage.bucket");
        }
        if (publicEndpoint == null || publicEndpoint.isBlank()) {
            publicEndpoint = endpoint;
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is required when app.storage.enabled=true");
        }
    }
}
