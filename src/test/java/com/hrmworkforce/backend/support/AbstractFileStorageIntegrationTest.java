package com.hrmworkforce.backend.support;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

public abstract class AbstractFileStorageIntegrationTest extends AbstractIntegrationTest {

    private static final String ACCESS_KEY = "test-access";
    private static final String SECRET_KEY = "test-secret-key";

    static final GenericContainer<?> STORAGE = minio();

    @SuppressWarnings("resource")
    private static GenericContainer<?> minio() {
        return new GenericContainer<>(DockerImageName.parse("bitnamilegacy/minio:2025.7.23-debian-12-r5"))
                .withEnv("MINIO_ROOT_USER", ACCESS_KEY)
                .withEnv("MINIO_ROOT_PASSWORD", SECRET_KEY)
                .withExposedPorts(9000)
                .waitingFor(Wait.forHttp("/minio/health/live").forPort(9000));
    }

    @SuppressWarnings({"resource", "unused"})
    private static GenericContainer<?> rustfs() {
        return new GenericContainer<>(DockerImageName.parse("rustfs/rustfs:1.0.1"))
                .withEnv("RUSTFS_VOLUMES", "/data")
                .withEnv("RUSTFS_ADDRESS", "0.0.0.0:9000")
                .withEnv("RUSTFS_ACCESS_KEY", ACCESS_KEY)
                .withEnv("RUSTFS_SECRET_KEY", SECRET_KEY)
                .withExposedPorts(9000)
                .waitingFor(Wait.forHttp("/health").forPort(9000));
    }

    static {
        STORAGE.start();
    }

    @DynamicPropertySource
    static void storageProperties(DynamicPropertyRegistry registry) {
        String endpoint = "http://" + STORAGE.getHost() + ":" + STORAGE.getMappedPort(9000);
        registry.add("app.storage.enabled", () -> "true");
        registry.add("app.storage.endpoint", () -> endpoint);
        registry.add("app.storage.region", () -> "us-east-1");
        registry.add("app.storage.access-key", () -> ACCESS_KEY);
        registry.add("app.storage.secret-key", () -> SECRET_KEY);
        registry.add("app.storage.bucket", () -> "hrm-files-test");
        registry.add("app.storage.create-bucket-if-missing", () -> "true");
    }
}
