package com.hrmworkforce.backend.infrastructure.storage;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.checksums.RequestChecksumCalculation;
import software.amazon.awssdk.core.checksums.ResponseChecksumValidation;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.net.URI;

/*
 Tạo ObjectStorage: bản S3 khi app.storage.enabled=true, ngược lại bản báo lỗi.
 */
@Configuration
@EnableConfigurationProperties(StorageProperties.class)
public class StorageConfig {

    @Bean
    public ObjectStorage objectStorage(StorageProperties properties) {
        if (!properties.enabled()) {
            return new DisabledObjectStorage();
        }
        var credentials = StaticCredentialsProvider.create(
                AwsBasicCredentials.create(properties.accessKey(), properties.secretKey()));
        var s3Configuration = S3Configuration.builder()
                .pathStyleAccessEnabled(properties.pathStyle())
                .build();
        Region region = Region.of(properties.region());

        S3Client s3 = S3Client.builder()
                .endpointOverride(URI.create(properties.endpoint()))
                .region(region)
                .credentialsProvider(credentials)
                .serviceConfiguration(s3Configuration)
                // SDK >= 2.30 mặc định gửi checksum CRC32 cho mọi request; kho S3-compatible (MinIO, RustFS, Supabase)
                // không phải bản nào cũng nhận. Chỉ gửi khi API bắt buộc.
                .requestChecksumCalculation(RequestChecksumCalculation.WHEN_REQUIRED)
                .responseChecksumValidation(ResponseChecksumValidation.WHEN_REQUIRED)
                .build();
        S3Presigner presigner = S3Presigner.builder()
                .endpointOverride(URI.create(properties.publicEndpoint()))
                .region(region)
                .credentialsProvider(credentials)
                .serviceConfiguration(s3Configuration)
                .build();

        S3ObjectStorage storage = new S3ObjectStorage(s3, presigner, properties.bucket());
        if (properties.createBucketIfMissing()) {
            storage.createBucketIfMissing();
        }
        return storage;
    }
}
