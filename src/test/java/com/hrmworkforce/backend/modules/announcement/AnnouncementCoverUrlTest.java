package com.hrmworkforce.backend.modules.announcement;

import com.hrmworkforce.backend.infrastructure.storage.ObjectStorage;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Link xem ảnh bìa với kho giả lập (môi trường test tắt kho thật). Điều quan trọng cần giữ: backend chỉ ký link cho ảnh
 * của bài mà người xem đã được phép xem; bài ngoài đối tượng nhận thì không ký, không lộ link.
 */
@Transactional
class AnnouncementCoverUrlTest extends AbstractIntegrationTest {

    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-00000000c004");

    private final UUID hanoi = UUID.randomUUID();
    private final UUID danang = UUID.randomUUID();
    private final UUID ptpm = UUID.randomUUID();

    @MockitoBean
    private ObjectStorage storage;

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestEmployeeFactory employees;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private JsonMapper jsonMapper;

    private User hrCompany;
    private User an;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        employees.ensureOrgUnits(hanoi, ptpm, null, null);
        employees.ensureOrgUnits(danang, ptpm, null, null);
        hrCompany = people.member("cover.hr-company@test.com", RoleCodes.HR, ptpm, null, danang);
        hrCompany.addRole(roleRepository.findByCode("HR_COMPANY").orElseThrow());
        userRepository.saveAndFlush(hrCompany);
        an = people.member("cover.an@test.com", RoleCodes.EMPLOYEE, ptpm, null, hanoi);
        when(storage.presignDownload(any(), any())).thenAnswer(inv -> new ObjectStorage.PresignedDownload(
                URI.create("https://files.test/" + inv.getArgument(0)), Instant.now().plus(Duration.ofMinutes(10))));
    }

    @AfterEach
    void tearDown() {
        people.logout();
        rolePermissionService.evictAll();
    }

    @Test
    void readersGetALinkForTheCoverOfPostsTheyMaySee() throws Exception {
        String visibleKey = coverKey();
        UUID visible = publishedWithCover("Cả công ty", "COMPANY", null, visibleKey);

        send(get("/api/announcements"), an, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].coverUrl").value("https://files.test/" + visibleKey));
        send(get("/api/announcements/" + visible), an, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coverUrl").value("https://files.test/" + visibleKey));
    }

    @Test
    void aCoverOfAPostOutsideTheAudienceIsNeverSigned() throws Exception {
        String hiddenKey = coverKey();
        UUID hidden = publishedWithCover("Chỉ Đà Nẵng", "OFFICE", danang, hiddenKey);
        // Người đăng thấy ảnh bài của mình khi tạo / đăng (đúng): chỉ xét những lần ký sau đó, khi người đọc gọi API
        clearInvocations(storage);

        // An ở Hà Nội: không thấy bài (danh sách rỗng, chi tiết 404) và backend không ký link cho ảnh của bài đó
        send(get("/api/announcements"), an, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").isEmpty());
        send(get("/api/announcements/" + hidden), an, null).andExpect(status().isNotFound());
        verify(storage, never()).presignDownload(eq(hiddenKey), any());
    }

    @Test
    void aPostWithoutACoverHasNoLinkAndSigningIsSkipped() throws Exception {
        UUID id = create(hrCompany, body("Không ảnh", "COMPANY", null, null));
        send(post("/api/announcements/" + id + "/publish"), hrCompany, null).andExpect(status().isOk());
        clearInvocations(storage);

        send(get("/api/announcements/" + id), an, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.coverFileId").doesNotExist())
                .andExpect(jsonPath("$.data.coverUrl").doesNotExist());
        verify(storage, never()).presignDownload(any(), any());
    }

    // ===== Hỗ trợ =====

    private String coverKey() {
        return "announcement/covers/test/" + UUID.randomUUID() + ".webp";
    }

    private UUID publishedWithCover(String title, String audience, UUID officeId, String objectKey) throws Exception {
        UUID fileId = UUID.randomUUID();
        jdbcTemplate.update("""
                insert into stored_files (id, purpose, object_key, content_type, size_bytes, status, owner_user_id,
                                          uploaded_at)
                values (?, 'ANNOUNCEMENT_COVER', ?, 'image/webp', 100, 'ACTIVE', ?, now())
                """, fileId, objectKey, hrCompany.getId());
        Map<String, Object> body = body(title, audience, officeId, null);
        body.put("coverFileId", fileId);
        UUID id = create(hrCompany, body);
        send(post("/api/announcements/" + id + "/publish"), hrCompany, null).andExpect(status().isOk());
        return id;
    }

    private Map<String, Object> body(String title, String audience, UUID officeId, UUID departmentId) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("title", title);
        body.put("content", "Nội dung của " + title);
        body.put("categoryId", OTHER);
        body.put("coverFileId", null);
        body.put("pinned", false);
        body.put("audienceType", audience);
        body.put("officeId", officeId);
        body.put("departmentId", departmentId);
        return body;
    }

    private UUID create(User actor, Map<String, Object> body) throws Exception {
        String json = send(post("/api/announcements"), actor, body).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(json, "$.data.id"));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, User actor, Object body) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, tokens.bearer(actor));
        if (body != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(jsonMapper.writeValueAsString(body));
        }
        return mockMvc.perform(request);
    }
}
