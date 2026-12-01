package com.hrmworkforce.backend.infrastructure.storage;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadBucketRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchBucketException;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PutObjectPresignRequest;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/*
 ObjectStorage trên giao thức S3 (AWS SDK v2). Một bản code dùng cho cả MinIO/RustFS (local) và Supabase Storage.
 Hai client: s3 gọi từ backend theo endpoint; presigner ký URL theo publicEndpoint
 (host mà trình duyệt thấy).
 */
@Slf4j
public class S3ObjectStorage implements ObjectStorage, AutoCloseable {

    private static final int HTTP_NOT_FOUND = 404;

    private final S3Client s3;
    private final S3Presigner presigner;
    private final String bucket;

    public S3ObjectStorage(S3Client s3, S3Presigner presigner, String bucket) {
        this.s3 = s3;
        this.presigner = presigner;
        this.bucket = bucket;
    }

    @Override
    public void put(String key, byte[] content, String contentType) {
        try {
            s3.putObject(PutObjectRequest.builder()
                            .bucket(bucket)
                            .key(key)
                            .contentType(contentType)
                            .contentLength((long) content.length)
                            .build(),
                    RequestBody.fromBytes(content));
        } catch (SdkException ex) {
            throw unavailable("put", key, ex);
        }
    }

    @Override
    public PresignedUpload presignUpload(String key, String contentType, long contentLength, Duration ttl) {
        try {
            PresignedPutObjectRequest presigned = presigner.presignPutObject(PutObjectPresignRequest.builder()
                    .signatureDuration(ttl)
                    .putObjectRequest(PutObjectRequest.builder()
                            .bucket(bucket)
                            .key(key)
                            .contentType(contentType)
                            .contentLength(contentLength)
                            .build())
                    .build());
            return new PresignedUpload(toUri(presigned.url()), browserHeaders(presigned.signedHeaders()),
                    presigned.expiration());
        } catch (SdkException ex) {
            throw unavailable("presign upload", key, ex);
        }
    }

    @Override
    public PresignedDownload presignDownload(String key, Duration ttl) {
        return presignDownload(key, ttl, null);
    }

    @Override
    public PresignedDownload presignDownload(String key, Duration ttl, String contentDisposition) {
        try {
            var presigned = presigner.presignGetObject(GetObjectPresignRequest.builder()
                    .signatureDuration(ttl)
                    .getObjectRequest(GetObjectRequest.builder().bucket(bucket).key(key)
                            .responseContentDisposition(contentDisposition).build())
                    .build());
            return new PresignedDownload(toUri(presigned.url()), presigned.expiration());
        } catch (SdkException ex) {
            throw unavailable("presign download", key, ex);
        }
    }

    @Override
    public Optional<ObjectInfo> head(String key) {
        try {
            HeadObjectResponse response = s3.headObject(b -> b.bucket(bucket).key(key));
            return Optional.of(new ObjectInfo(response.contentLength(), response.contentType()));
        } catch (NoSuchKeyException ex) {
            return Optional.empty();
        } catch (S3Exception ex) {
            if (ex.statusCode() == HTTP_NOT_FOUND) {
                return Optional.empty();
            }
            throw unavailable("head", key, ex);
        } catch (SdkException ex) {
            throw unavailable("head", key, ex);
        }
    }

    @Override
    public void delete(String key) {
        try {
            s3.deleteObject(b -> b.bucket(bucket).key(key));
        } catch (SdkException ex) {
            throw unavailable("delete", key, ex);
        }
    }

    // Tạo bucket nếu chưa có. Chỉ gọi khi app.storage.create-bucket-if-missing=true (kho local).
    public void createBucketIfMissing() {
        try {
            s3.headBucket(HeadBucketRequest.builder().bucket(bucket).build());
        } catch (NoSuchBucketException ex) {
            s3.createBucket(b -> b.bucket(bucket));
            log.info("Created storage bucket '{}'", bucket);
        } catch (S3Exception ex) {
            if (ex.statusCode() != HTTP_NOT_FOUND) {
                throw ex;
            }
            s3.createBucket(b -> b.bucket(bucket));
            log.info("Created storage bucket '{}'", bucket);
        }
    }

    @Override
    public void close() {
        presigner.close();
        s3.close();
    }

    // Header trình duyệt phải gửi kèm. Bỏ host: trình duyệt tự đặt và không cho JS ghi đè.
    private static Map<String, String> browserHeaders(Map<String, List<String>> signedHeaders) {
        Map<String, String> headers = new LinkedHashMap<>();
        signedHeaders.forEach((name, values) -> {
            if (!"host".equalsIgnoreCase(name)) {
                headers.put(name, String.join(",", values));
            }
        });
        return headers;
    }

    private static URI toUri(java.net.URL url) {
        try {
            return url.toURI();
        } catch (URISyntaxException ex) {
            throw new IllegalStateException("Presigned URL is not a valid URI", ex);
        }
    }

    private static BusinessException unavailable(String operation, String key, Exception cause) {
        // Không log nội dung file; khóa object không chứa dữ liệu cá nhân (xem FileService.buildObjectKey).
        log.warn("Storage {} failed for key {}: {}", operation, key, cause.getMessage());
        return new BusinessException(ErrorCode.STORAGE_UNAVAILABLE);
    }
}
