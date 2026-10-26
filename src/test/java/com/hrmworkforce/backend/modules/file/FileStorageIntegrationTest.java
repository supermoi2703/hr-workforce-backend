package com.hrmworkforce.backend.modules.file;

import com.hrmworkforce.backend.infrastructure.storage.ObjectStorage;
import com.hrmworkforce.backend.modules.file.enums.FilePurpose;
import com.hrmworkforce.backend.modules.file.service.FileService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.utility.DockerImageName;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Luồng file đầu–cuối trên kho S3 thật (MinIO trong Docker, cùng image với docker-compose.yml):
 presigned PUT từ "trình duyệt", xác nhận, presigned GET, phân quyền xem, và backend tự ghi file.
 Bật kho file bằng DynamicPropertySource nên class này dùng một Spring context riêng.
 MinIO lỗi thì đổi STORAGE = rustfs() (cùng giao thức S3, không phải sửa test).
 */
class FileStorageIntegrationTest extends AbstractIntegrationTest {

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

    private final HttpClient http = HttpClient.newHttpClient();

    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private FileService fileService;
    @Autowired
    private ObjectStorage objectStorage;

    @BeforeEach
    @AfterEach
    void cleanUp() {
        jdbcTemplate.update("delete from stored_files");
        jdbcTemplate.update("delete from users where email like 'file.%@test.com'");
    }

    @Test
    void browserUploadThenCompleteThenDownload() throws Exception {
        User owner = users.create("file.owner@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        byte[] content = "%PDF-1.4 giay kham benh".getBytes(StandardCharsets.UTF_8);

        String body = requestUploadUrl(owner, content.length);
        String fileId = JsonPath.read(body, "$.data.fileId");
        String uploadUrl = JsonPath.read(body, "$.data.uploadUrl");
        Map<String, String> headers = JsonPath.read(body, "$.data.headers");

        assertThat(put(uploadUrl, headers, content)).isEqualTo(200);

        mockMvc.perform(post("/api/files/{id}/complete", fileId)
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(owner)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.originalName").value("giay-kham.pdf"));

        String download = mockMvc.perform(get("/api/files/{id}/download-url", fileId)
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(owner)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        HttpResponse<byte[]> fetched = http.send(
                HttpRequest.newBuilder(URI.create(JsonPath.read(download, "$.data.url"))).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(fetched.statusCode()).isEqualTo(200);
        assertThat(fetched.body()).isEqualTo(content);
    }

    @Test
    void uploadWithDifferentSizeIsRejectedByStorageAndCannotComplete() throws Exception {
        User owner = users.create("file.size@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        String body = requestUploadUrl(owner, 100);
        String fileId = JsonPath.read(body, "$.data.fileId");
        Map<String, String> headers = JsonPath.read(body, "$.data.headers");

        int putStatus = put(JsonPath.read(body, "$.data.uploadUrl"), headers, new byte[50]);
        assertThat(putStatus).isGreaterThanOrEqualTo(400);

        mockMvc.perform(post("/api/files/{id}/complete", fileId)
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(owner)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FILE_UPLOAD_INCOMPLETE"));
    }

    @Test
    void serverStoreIsVisibleToOwnerAndHrButNotOtherEmployees() throws Exception {
        User employee = users.create("file.emp@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        User other = users.create("file.other@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        User hr = users.create("file.hr@test.com", UserStatus.ACTIVE, RoleCodes.HR);

        var stored = fileService.store(FilePurpose.CHECKIN_PHOTO, new byte[]{1, 2, 3, 4}, "image/webp",
                employee.getId());
        assertThat(jdbcTemplate.queryForObject(
                "select object_key from stored_files where id = ?", String.class, stored.id()))
                .satisfies(key -> assertThat(objectStorage.head(key)).isPresent());

        mockMvc.perform(get("/api/files/{id}/download-url", stored.id())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(employee)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/files/{id}/download-url", stored.id())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/files/{id}/download-url", stored.id())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(other)))
                .andExpect(status().isNotFound());
    }

    @Test
    void cannotRequestUploadUrlForServerOnlyPurpose() throws Exception {
        User owner = users.create("file.purpose@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        mockMvc.perform(post("/api/files/upload-url")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"purpose":"CHECKIN_PHOTO","fileName":"a.webp","contentType":"image/webp","sizeBytes":10}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FILE_UPLOAD_NOT_ALLOWED"));
    }

    @Test
    void anonymousCannotUseFileApi() throws Exception {
        mockMvc.perform(post("/api/files/upload-url").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    private String requestUploadUrl(User owner, long size) throws Exception {
        return mockMvc.perform(post("/api/files/upload-url")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(owner))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"purpose":"LEAVE_ATTACHMENT","fileName":"giay-kham.pdf",
                                 "contentType":"application/pdf","sizeBytes":%d}
                                """.formatted(size)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    // Giả lập trình duyệt: PUT nội dung kèm header đã ký. Content-Length do HttpClient tự đặt theo nội dung.
    private int put(String url, Map<String, String> headers, byte[] content) throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
                .PUT(HttpRequest.BodyPublishers.ofByteArray(content));
        headers.forEach((name, value) -> {
            if (!"content-length".equalsIgnoreCase(name)) {
                request.header(name, value);
            }
        });
        return http.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
