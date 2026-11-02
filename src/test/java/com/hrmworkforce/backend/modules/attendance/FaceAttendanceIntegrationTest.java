package com.hrmworkforce.backend.modules.attendance;

import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.face.client.FaceEmbedding;
import com.hrmworkforce.backend.modules.face.client.FaceServiceClient;
import com.hrmworkforce.backend.modules.face.service.FaceGallery;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Luồng đầu–cuối: HR đăng ký khuôn mặt → kiosk nhận diện 1:N và ghi lần chấm → chặn chấm trùng → nhân viên xem
 lịch sử của mình → chấm công cá nhân 1:1. face-service được giả lập (trả embedding cố định theo nội dung ảnh);
 ảnh vuông không có nên không đụng tới kho file. Kiểm tra luôn cột real[] lưu/đọc đúng qua Hibernate.
 */
@Transactional
class FaceAttendanceIntegrationTest extends AbstractIntegrationTest {

    // "Ảnh" giả: nội dung khác nhau → embedding khác nhau.
    private static final byte[] AN_PHOTO = "an".getBytes();
    private static final byte[] AN_PHOTO_2 = "an-2".getBytes();
    private static final byte[] STRANGER_PHOTO = "stranger".getBytes();

    @MockitoBean
    private FaceServiceClient faceServiceClient;

    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestEmployeeFactory employees;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private FaceGallery gallery;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @PersistenceContext
    private EntityManager entityManager;

    private String hrToken;
    private String anToken;
    private Employee an;

    @BeforeEach
    void setUp() {
        gallery.invalidate();
        User hr = users.create("face.hr@test.com", UserStatus.ACTIVE, "HR");
        employees.link(hr, employees.create("face.hr@test.com"));
        hrToken = tokens.bearer(hr);

        an = employees.create("face.an@test.com");
        User anUser = employees.link(users.create("face.an@test.com", UserStatus.ACTIVE, "EMPLOYEE"), an);
        anToken = tokens.bearer(anUser);

        // Hai vector gần nhau (cùng người, cosine ≈ 0,8) và một vector vuông góc (người lạ, cosine = 0).
        stubEmbedding(AN_PHOTO, unit(0, 1.0f, 1, 0.0f));
        stubEmbedding(AN_PHOTO_2, unit(0, 0.8f, 1, 0.6f));
        stubEmbedding(STRANGER_PHOTO, unit(2, 1.0f, 3, 0.0f));
    }

    @AfterEach
    void tearDown() {
        // Transaction của test rollback nên sự kiện AFTER_COMMIT không chạy: tự xóa bộ nhớ đệm.
        gallery.invalidate();
    }

    @Test
    void hrEnrollsThenKioskRecognizesAndRecordsOnePunch() throws Exception {
        enroll(AN_PHOTO, AN_PHOTO_2, AN_PHOTO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.templates.length()").value(3));
        entityManager.flush();
        Float stored = jdbcTemplate.queryForObject(
                "select t.embedding[1] from face_templates t join face_profiles p on p.id = t.profile_id"
                        + " where p.employee_id = ? limit 1", Float.class, an.getId());
        assertThat(stored).isNotNull();
        gallery.invalidate();

        kioskScan(AN_PHOTO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECORDED"))
                .andExpect(jsonPath("$.data.employee.id").value(an.getId().toString()))
                .andExpect(jsonPath("$.data.level").value("HIGH"))
                .andExpect(jsonPath("$.data.punch.source").value("KIOSK"));

        // Quét lại ngay: trong khoảng chặn trùng (2 phút) → không ghi thêm.
        kioskScan(AN_PHOTO).andExpect(jsonPath("$.data.status").value("DUPLICATE"));
        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject("select count(*) from attendance_punches where employee_id = ?",
                Integer.class, an.getId())).isEqualTo(1);

        // Nhân viên xem lịch sử của mình.
        LocalDate today = LocalDate.now();
        mockMvc.perform(get("/api/attendance-punches")
                        .param("from", today.minusDays(1).toString()).param("to", today.plusDays(1).toString())
                        .header("Authorization", anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].employee.id").value(an.getId().toString()));
    }

    @Test
    void strangerIsNotRecognizedAndNothingIsRecorded() throws Exception {
        enroll(AN_PHOTO, AN_PHOTO_2, AN_PHOTO).andExpect(status().isOk());
        gallery.invalidate();

        kioskScan(STRANGER_PHOTO)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("NOT_RECOGNIZED"))
                .andExpect(jsonPath("$.data.employee").doesNotExist());
        assertThat(jdbcTemplate.queryForObject("select count(*) from attendance_punches", Integer.class)).isZero();
    }

    @Test
    void enrollmentNeedsConsentAndConsistentPhotos() throws Exception {
        mockMvc.perform(enrollRequest(AN_PHOTO, AN_PHOTO_2, AN_PHOTO).param("consent", "false")
                        .header("Authorization", hrToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("FACE_CONSENT_REQUIRED"));

        enroll(AN_PHOTO, AN_PHOTO_2, STRANGER_PHOTO)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("FACE_ENROLL_INCONSISTENT"));
    }

    @Test
    void employeePunchesWithOwnFaceButNotWithSomeoneElses() throws Exception {
        enroll(AN_PHOTO, AN_PHOTO_2, AN_PHOTO).andExpect(status().isOk());
        gallery.invalidate();

        mockMvc.perform(multipart("/api/attendance-punches/me").file(image(STRANGER_PHOTO))
                        .header("Authorization", anToken))
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("FACE_NOT_MATCHED"));

        mockMvc.perform(multipart("/api/attendance-punches/me").file(image(AN_PHOTO))
                        .header("Authorization", anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECORDED"))
                .andExpect(jsonPath("$.data.punch.source").value("WEB"));
    }

    @Test
    void onlyHrRunsTheKioskAndManagesFaces() throws Exception {
        mockMvc.perform(multipart("/api/kiosk/scans").file(image(AN_PHOTO)).header("Authorization", anToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(enrollRequest(AN_PHOTO, AN_PHOTO_2, AN_PHOTO).param("consent", "true")
                        .header("Authorization", anToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(multipart("/api/kiosk/scans").file(image(AN_PHOTO)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/kiosk/scans/" + UUID.randomUUID() + "/confirmation")
                        .contentType("application/json").content("{\"accepted\":true}")
                        .header("Authorization", hrToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PUNCH_CONFIRMATION_NOT_FOUND"));
    }

    private ResultActions enroll(byte[]... photos) throws Exception {
        return mockMvc.perform(enrollRequest(photos).param("consent", "true").header("Authorization", hrToken));
    }

    private MockMultipartHttpServletRequestBuilder enrollRequest(byte[]... photos) {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/face-profiles/" + an.getId());
        for (byte[] photo : photos) {
            request.file(new MockMultipartFile("photos", "photo.jpg", "image/jpeg", photo));
        }
        return request;
    }

    private ResultActions kioskScan(byte[] photo) throws Exception {
        return mockMvc.perform(multipart("/api/kiosk/scans").file(image(photo)).header("Authorization", hrToken));
    }

    private static MockMultipartFile image(byte[] content) {
        return new MockMultipartFile("image", "frame.jpg", "image/jpeg", content);
    }

    private void stubEmbedding(byte[] photo, float[] vector) {
        when(faceServiceClient.embed(argThat(bytes -> bytes != null && Arrays.equals(bytes, photo))))
                .thenReturn(new FaceEmbedding("buffalo_l", vector, 0.9, null, Map.of("total", 300.0)));
    }

    private static float[] unit(int i, float a, int j, float b) {
        float[] v = new float[512];
        v[i] = a;
        v[j] = b;
        return v;
    }
}
