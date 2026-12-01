package com.hrmworkforce.backend.modules.employee;

import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractFileStorageIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Ảnh đại diện đầu–cuối trên kho thật: tải lên bằng presigned URL, gắn vào hồ sơ của mình, link xuất hiện ở danh sách
 và chi tiết (hồ sơ, tài khoản), từ chối file không phải ảnh đại diện đã tải xong của chính mình.
 */
@Transactional
class EmployeeAvatarIntegrationTest extends AbstractFileStorageIntegrationTest {

    private static final byte[] PHOTO = "anh dai dien".getBytes(StandardCharsets.UTF_8);

    private final HttpClient http = HttpClient.newHttpClient();

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestEmployeeFactory employees;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EntityManager entityManager;

    private User an;
    private User nga;
    private User hr;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        UUID office = UUID.randomUUID();
        UUID department = UUID.randomUUID();
        employees.ensureOrgUnits(office, department, null, UUID.randomUUID());
        an = people.member("avatar.an@test.com", RoleCodes.EMPLOYEE, department, null, office);
        nga = people.member("avatar.nga@test.com", RoleCodes.EMPLOYEE, department, null, office);
        hr = people.member("avatar.hr@test.com", RoleCodes.HR, department, null, office);
    }

    @Test
    void ownerUploadsAPhotoAndEveryoneAllowedToSeeTheProfileGetsALink() throws Exception {
        myAvatar(an).andExpect(status().isOk()).andExpect(jsonPath("$.data.avatarUrl").value(nullValue()));

        String fileId = uploadAvatar(an);
        String url = JsonPath.read(change(an, fileId).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.data.avatarUrl");

        HttpResponse<byte[]> fetched = http.send(HttpRequest.newBuilder(URI.create(url)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertThat(fetched.body()).isEqualTo(PHOTO);
        myAvatar(an).andExpect(jsonPath("$.data.avatarUrl", containsString("employee/avatars")));
        mockMvc.perform(get("/api/employees/{id}", an.getEmployeeId()).header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(jsonPath("$.data.avatarUrl", containsString("employee/avatars")));
        mockMvc.perform(get("/api/employees").param("keyword", "avatar.an")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(jsonPath("$.data.content[0].avatarUrl", containsString("employee/avatars")));
        mockMvc.perform(get("/api/users").param("keyword", "avatar.an")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(jsonPath("$.data.content[0].avatarUrl", containsString("employee/avatars")));
        mockMvc.perform(get("/api/users/{id}", an.getId()).header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(jsonPath("$.data.avatarUrl", containsString("employee/avatars")));
        mockMvc.perform(get("/api/users").param("keyword", "avatar.nga")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(jsonPath("$.data.content[*].avatarUrl", contains(nullValue())));
        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from audit_logs where action = 'EMPLOYEE_UPDATED' and target_id = ?",
                Long.class, an.getEmployeeId().toString())).isEqualTo(1);
    }

    @Test
    void onlyOwnFinishedAvatarUploadsAreAccepted() throws Exception {
        String someoneElses = uploadAvatar(nga);
        change(an, someoneElses).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_AVATAR_INVALID"));

        String unfinished = JsonPath.read(requestUpload(an, "AVATAR", "image/webp", PHOTO.length)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString(), "$.data.fileId");
        change(an, unfinished).andExpect(jsonPath("$.code").value("EMPLOYEE_AVATAR_INVALID"));

        String cover = upload(an, "ANNOUNCEMENT_COVER");
        change(an, cover).andExpect(jsonPath("$.code").value("EMPLOYEE_AVATAR_INVALID"));

        change(an, UUID.randomUUID().toString()).andExpect(jsonPath("$.code").value("EMPLOYEE_AVATAR_INVALID"));
        myAvatar(an).andExpect(jsonPath("$.data.avatarUrl").value(nullValue()));
    }

    @Test
    void uploadRulesLimitTypeAndSize() throws Exception {
        requestUpload(an, "AVATAR", "application/pdf", 10)
                .andExpect(jsonPath("$.code").value("FILE_TYPE_NOT_ALLOWED"));
        requestUpload(an, "AVATAR", "image/webp", 1024 * 1024 + 1)
                .andExpect(jsonPath("$.code").value("FILE_TOO_LARGE"));
    }

    @Test
    void ownerRemovesThePhoto() throws Exception {
        change(an, uploadAvatar(an)).andExpect(status().isOk());

        mockMvc.perform(delete("/api/employees/me/avatar").header(HttpHeaders.AUTHORIZATION, tokens.bearer(an)))
                .andExpect(status().isOk());

        myAvatar(an).andExpect(jsonPath("$.data.avatarUrl").value(nullValue()));
    }

    @Test
    void anAccountWithoutProfileHasNoPhoto() throws Exception {
        User admin = users.create("avatar.admin@test.com", UserStatus.ACTIVE, RoleCodes.ADMIN);

        myAvatar(admin).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("EMPLOYEE_PROFILE_REQUIRED"));
        change(admin, uploadAvatar(admin)).andExpect(jsonPath("$.code").value("EMPLOYEE_PROFILE_REQUIRED"));
        // Tài khoản không có hồ sơ vẫn mở được chi tiết
        mockMvc.perform(get("/api/users/{id}", admin.getId()).header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.avatarUrl").value(nullValue()));
    }

    private ResultActions myAvatar(User user) throws Exception {
        return mockMvc.perform(get("/api/employees/me/avatar")
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)));
    }

    private ResultActions change(User user, String fileId) throws Exception {
        return mockMvc.perform(put("/api/employees/me/avatar")
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(user))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"fileId\":\"%s\"}".formatted(fileId)));
    }

    private ResultActions requestUpload(User user, String purpose, String contentType, long size) throws Exception {
        return mockMvc.perform(post("/api/files/upload-url")
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(user))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"purpose":"%s","fileName":"anh.webp","contentType":"%s","sizeBytes":%d}
                        """.formatted(purpose, contentType, size)));
    }

    private String uploadAvatar(User user) throws Exception {
        return upload(user, "AVATAR");
    }

    // Cả ba bước như trình duyệt: xin URL, PUT lên kho, báo đã xong.
    private String upload(User user, String purpose) throws Exception {
        String body = requestUpload(user, purpose, "image/webp", PHOTO.length)
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        String fileId = JsonPath.read(body, "$.data.fileId");
        Map<String, String> headers = JsonPath.read(body, "$.data.headers");
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(JsonPath.read(body, "$.data.uploadUrl")))
                .PUT(HttpRequest.BodyPublishers.ofByteArray(PHOTO));
        headers.forEach((name, value) -> {
            if (!"content-length".equalsIgnoreCase(name)) {
                request.header(name, value);
            }
        });
        assertThat(http.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(200);
        mockMvc.perform(post("/api/files/{id}/complete", fileId)
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)))
                .andExpect(status().isOk());
        return fileId;
    }
}
