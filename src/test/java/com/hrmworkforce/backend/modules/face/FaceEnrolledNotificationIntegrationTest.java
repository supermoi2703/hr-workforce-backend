package com.hrmworkforce.backend.modules.face;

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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

// Kịch bản F2-1..F2-5 trong tools/cards/F2-face-enrolled-be.md.
@Transactional
class FaceEnrolledNotificationIntegrationTest extends AbstractIntegrationTest {

    private static final String SELF = "/api/face-consents/me";
    private static final String PROFILE = "/api/face-profiles/{employeeId}";
    private static final int CURRENT_VERSION = 2;

    @MockitoBean
    private FaceServiceClient faceServiceClient;
    @Autowired
    private FaceGallery gallery;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestEmployeeFactory employees;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private JdbcTemplate jdbc;

    private final UUID hanoi = UUID.randomUUID();
    private Employee an;
    private User employee;
    private User hr;

    @BeforeEach
    void setUp() {
        an = employees.create("enrolled-an@test.com", null, hanoi);
        employee = account(an, "EMPLOYEE");
        hr = account(employees.create("enrolled-hr@test.com", null, hanoi), "HR");
        float[] vector = new float[512];
        vector[0] = 1;
        when(faceServiceClient.embed(any())).thenReturn(new FaceEmbedding("buffalo_l", vector, 0.9, null, Map.of()));
        gallery.invalidate();
    }

    @AfterEach
    void tearDown() {
        gallery.invalidate();
    }

    @Test
    @DisplayName("F2-1 HR enrolls 3 photos: the employee gets one FACE_ENROLLED with photoCount 3 and the consent link")
    void F2_1_employeeIsNotifiedAfterEnrollment() throws Exception {
        accept(employee);
        enroll(an, 3).andExpect(status().isCreated());

        List<Map<String, Object>> rows = notificationsOf(employee);
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst()).containsEntry("link", "/attendance/face-consent");
        assertThat(rows.getFirst().get("params").toString()).contains("\"photoCount\": 3");
    }

    @Test
    @DisplayName("F2-2 the acting HR does not receive FACE_ENROLLED")
    void F2_2_actingHrIsNotNotified() throws Exception {
        accept(employee);
        enroll(an, 3).andExpect(status().isCreated());

        assertThat(notificationsOf(hr)).isEmpty();
    }

    @Test
    @DisplayName("F2-3 enrolling again adds a new notification (dedup does not swallow it)")
    void F2_3_reEnrollmentNotifiesAgain() throws Exception {
        accept(employee);
        enroll(an, 3).andExpect(status().isCreated());
        enroll(an, 4).andExpect(status().isCreated());

        List<Map<String, Object>> rows = notificationsOf(employee);
        assertThat(rows).hasSize(2);
        assertThat(rows).anySatisfy(row -> assertThat(row.get("params").toString()).contains("\"photoCount\": 4"));
    }

    @Test
    @DisplayName("F2-4 employee without an account: enrollment succeeds, no notification, no error")
    void F2_4_employeeWithoutAccountIsNotNotified() throws Exception {
        Employee noAccount = employees.create("enrolled-none@test.com", null, hanoi);
        jdbc.update("""
                insert into face_consent_records
                    (employee_id, policy_version, source, content_vi, content_en, recorded_by_user_id, consented_at)
                values (?, ?, 'EMPLOYEE', 'vi', 'en', ?, now())
                """, noAccount.getId(), CURRENT_VERSION, hr.getId());

        enroll(noAccount, 3).andExpect(status().isCreated());

        assertThat(jdbc.queryForObject("select count(*) from notifications where type = 'FACE_ENROLLED'",
                Integer.class)).isZero();
    }

    @Test
    @DisplayName("F2-5 GET /me before enrollment, after enrollment, after revoke: null / date + count / null")
    void F2_5_selfConsentShowsFaceStatus() throws Exception {
        accept(employee);
        self().andExpect(status().isOk())
                .andExpect(jsonPath("$.data.faceEnrolledAt").doesNotExist())
                .andExpect(jsonPath("$.data.facePhotoCount").doesNotExist());

        enroll(an, 4).andExpect(status().isCreated());
        self().andExpect(status().isOk())
                .andExpect(jsonPath("$.data.faceEnrolledAt").isString())
                .andExpect(jsonPath("$.data.facePhotoCount").value(4));

        mockMvc.perform(delete(PROFILE, an.getId()).header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isOk());
        self().andExpect(status().isOk())
                .andExpect(jsonPath("$.data.faceEnrolledAt").doesNotExist())
                .andExpect(jsonPath("$.data.facePhotoCount").doesNotExist());
    }

    private List<Map<String, Object>> notificationsOf(User user) {
        return jdbc.queryForList("select link, params::text as params from notifications "
                + "where type = 'FACE_ENROLLED' and recipient_user_id = ?", user.getId());
    }

    private User account(Employee person, String role) {
        return employees.link(users.create(person.getWorkEmail(), UserStatus.ACTIVE, role), person);
    }

    private void accept(User user) throws Exception {
        mockMvc.perform(post(SELF).header(HttpHeaders.AUTHORIZATION, tokens.bearer(user))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":%d}".formatted(CURRENT_VERSION)))
                .andExpect(status().isOk());
    }

    private ResultActions self() throws Exception {
        return mockMvc.perform(get(SELF).header(HttpHeaders.AUTHORIZATION, tokens.bearer(employee)));
    }

    private ResultActions enroll(Employee person, int photoCount) throws Exception {
        var request = multipart(PROFILE, person.getId()).header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr));
        for (int i = 0; i < photoCount; i++) {
            request.file(new MockMultipartFile("photos", "photo.jpg", "image/jpeg", new byte[]{1, 2, 3}));
        }
        return mockMvc.perform(request);
    }
}
