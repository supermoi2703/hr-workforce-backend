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
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class FaceConsentIntegrationTest extends AbstractIntegrationTest {

    private static final String SELF = "/api/face-consents/me";
    private static final String PROFILE = "/api/face-profiles/{employeeId}";
    private static final String WITHDRAWAL = SELF + "/withdrawal-request";
    private static final int CURRENT_VERSION = 2;
    private static final byte[] IMAGE = {1, 2, 3};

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
    @Autowired
    private EntityManager entities;

    private final UUID hanoi = UUID.randomUUID();
    private final UUID danang = UUID.randomUUID();
    private Employee an;
    private User employee;
    private User hr;

    @BeforeEach
    void setUp() {
        an = employees.create("consent-an@test.com", null, hanoi);
        employee = account(an, "EMPLOYEE");
        hr = account(employees.create("consent-hr@test.com", null, hanoi), "HR");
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
    void CS_1_selfAcceptanceStoresExactBilingualSnapshotAndServerVersion() throws Exception {
        String body = self(employee).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentVersion").value(CURRENT_VERSION))
                .andExpect(jsonPath("$.data.status").value("NOT_CONSENTED"))
                .andExpect(jsonPath("$.data.canRequestWithdrawal").value(false))
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        String vi = JsonPath.read(body, "$.data.contentVi");
        String en = JsonPath.read(body, "$.data.contentEn");
        assertThat(vi).contains("dữ liệu cá nhân nhạy cảm");
        assertThat(en).contains("sensitive personal data");

        accept(employee, CURRENT_VERSION).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CURRENT"))
                .andExpect(jsonPath("$.data.consentedVersion").value(CURRENT_VERSION));

        assertThat(recordOf(an.getId())).containsEntry("policy_version", CURRENT_VERSION)
                .containsEntry("content_vi", vi)
                .containsEntry("content_en", en)
                .containsEntry("source", "EMPLOYEE")
                .containsEntry("recorded_by_user_id", employee.getId())
                .hasEntrySatisfying("consented_at", value -> assertThat(value).isNotNull());
    }

    @Test
    void CS_2_hrCannotEnrollWhenEmployeeHasNotConsented() throws Exception {
        mockMvc.perform(enrollRequest(an).param("consent", "true").param("consentVersion", "1"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));
        assertThat(jdbc.queryForObject("select count(*) from face_profiles where employee_id = ?",
                Integer.class, an.getId())).isZero();
        verifyNoInteractions(faceServiceClient);
    }

    @Test
    void CS_3_hrCanEnrollAfterSelfConsentAndProfileLinksTheRecord() throws Exception {
        accept(employee, CURRENT_VERSION).andExpect(status().isOk());
        enroll(an).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.consentVersion").value(Integer.toString(CURRENT_VERSION)))
                .andExpect(jsonPath("$.data.templates.length()").value(3));
        entities.flush();
        assertThat(jdbc.queryForObject("select consent_record_id from face_profiles where employee_id = ?",
                UUID.class, an.getId())).isEqualTo(recordOf(an.getId()).get("id"));
    }

    @Test
    void CS_4_employeeCannotSubmitConsentForAnotherEmployee() throws Exception {
        Employee em = employees.create("consent-em@test.com", null, hanoi);
        mockMvc.perform(post("/api/face-consents/{id}", em.getId()).header(HttpHeaders.AUTHORIZATION, token(employee))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"version\":%d}".formatted(CURRENT_VERSION)))
                .andExpect(status().isNotFound());
        mockMvc.perform(post(SELF).param("employeeId", em.getId().toString())
                        .header(HttpHeaders.AUTHORIZATION, token(employee)).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":%d}".formatted(CURRENT_VERSION)))
                .andExpect(status().isOk());
        assertThat(recordCount(an.getId())).isEqualTo(1);
        assertThat(recordCount(em.getId())).isZero();
    }

    @Test
    void CS_5_repeatingConsentIsIdempotent() throws Exception {
        accept(employee, CURRENT_VERSION).andExpect(status().isOk());
        Map<String, Object> first = recordOf(an.getId());

        accept(employee, CURRENT_VERSION).andExpect(status().isOk());

        assertThat(recordCount(an.getId())).isEqualTo(1);
        assertThat(recordOf(an.getId())).isEqualTo(first);
    }

    @Test
    void CS_6_v2PhotoNoticeKeepsV1AndExistingProfilesUsable() throws Exception {
        jdbc.update("delete from face_consent_versions where version = ?", CURRENT_VERSION);
        Map<String, Object> originalTerms = jdbc.queryForMap("select * from face_consent_versions where version = 1");
        accept(employee, 1).andExpect(status().isOk());
        enroll(an).andExpect(status().isCreated());
        Map<String, Object> before = recordOf(an.getId());
        String migration = new ClassPathResource("db/migration/V20261129_5__face_consent_attendance_photo_notice.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        jdbc.execute(migration);
        gallery.invalidate();

        self(employee).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.currentVersion").value(CURRENT_VERSION))
                .andExpect(jsonPath("$.data.contentVi").value(originalTerms.get("content_vi") + "\n\n"
                        + "Ảnh chấm công chỉ tôi và bộ phận Nhân sự được xem. Mỗi ngày hệ thống chỉ giữ ảnh lần chấm đầu "
                        + "và lần cuối, và xóa ảnh sau thời hạn lưu của công ty (mặc định 90 ngày). Giờ chấm công vẫn được giữ lại."))
                .andExpect(jsonPath("$.data.contentEn").value(originalTerms.get("content_en") + "\n\n"
                        + "Only Human Resources and I can view my attendance photos. Each day, the system keeps only the "
                        + "photos from the first and last punches and deletes them after the company's retention period "
                        + "(90 days by default). Attendance timestamps are retained."))
                .andExpect(jsonPath("$.data.status").value("PREVIOUS_VERSION"));
        assertThat(jdbc.queryForMap("select * from face_consent_versions where version = 1"))
                .isEqualTo(originalTerms);
        accept(employee, 1).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_VERSION_MISMATCH"));
        enroll(an).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));
        mockMvc.perform(get(PROFILE, an.getId()).header(HttpHeaders.AUTHORIZATION, token(hr)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.consentVersion").value("1"));
        mockMvc.perform(multipart("/api/attendance-punches/me")
                        .file(new MockMultipartFile("image", "photo.jpg", "image/jpeg", IMAGE))
                        .header(HttpHeaders.AUTHORIZATION, token(employee)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECORDED"));
        assertThat(recordOf(an.getId())).isEqualTo(before);
    }

    @Test
    void CS_7_withdrawalNotifiesScopedHrOnceAndHrRemovesEmbeddingsAndCompletesIt() throws Exception {
        User remoteHr = account(employees.create("consent-em-hr@test.com", null, danang), "HR");
        User companyHr = users.createCompanyHr("consent-company-hr@test.com");
        accept(employee, CURRENT_VERSION).andExpect(status().isOk());
        enroll(an).andExpect(status().isCreated());

        withdraw(employee).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WITHDRAWAL_REQUESTED"))
                .andExpect(jsonPath("$.data.withdrawalRequestedAt").isString());
        withdraw(employee).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WITHDRAWAL_REQUESTED"));
        accept(employee, CURRENT_VERSION).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_WITHDRAWAL_PENDING"));

        assertThat(jdbc.queryForList("""
                select recipient_user_id from notifications
                where type = 'FACE_CONSENT_WITHDRAWAL_REQUESTED'
                    and link = '/attendance/face-profiles?consent=withdrawal-requested'
                    and params = '{}'::jsonb
                """, UUID.class)).containsExactlyInAnyOrder(hr.getId(), companyHr.getId());
        mockMvc.perform(delete(PROFILE, an.getId()).header(HttpHeaders.AUTHORIZATION, token(remoteHr)))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete(PROFILE, an.getId()).header(HttpHeaders.AUTHORIZATION, token(hr)))
                .andExpect(status().isOk());
        entities.flush();
        assertThat(jdbc.queryForObject("""
                select count(*) from face_templates t join face_profiles f on t.profile_id = f.id
                where f.employee_id = ?
                """, Integer.class, an.getId())).isZero();
        assertThat(jdbc.queryForObject("select status from face_profiles where employee_id = ?", String.class, an.getId()))
                .isEqualTo("REVOKED");
        withdraw(employee).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("WITHDRAWN"))
                .andExpect(jsonPath("$.data.withdrawnAt").isString());
        accept(employee, CURRENT_VERSION).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CURRENT"));
        assertThat(recordCount(an.getId())).isEqualTo(2);
        assertThat(jdbc.queryForObject("select count(*) from face_consent_records where employee_id = ? and withdrawn_at is not null",
                Integer.class, an.getId())).isEqualTo(1);
    }

    @Test
    void CS_8_hrListShowsCurrentAndPendingConsentAndScopesTheReviewFilter() throws Exception {
        User em = account(employees.create("consent-em@test.com", null, danang), "EMPLOYEE");
        accept(em, CURRENT_VERSION).andExpect(status().isOk());
        withdraw(em).andExpect(status().isOk());

        listAn(false).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].faceConsentStatus").value("NOT_CONSENTED"))
                .andExpect(jsonPath("$.data.content[0].canEnroll").value(false));
        accept(employee, CURRENT_VERSION).andExpect(status().isOk());
        listAn(false).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].faceConsentStatus").value("CURRENT"))
                .andExpect(jsonPath("$.data.content[0].canEnroll").value(true));
        withdraw(employee).andExpect(status().isOk());

        mockMvc.perform(get("/api/face-profiles").param("withdrawalRequested", "true")
                        .header(HttpHeaders.AUTHORIZATION, token(hr)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].employeeId").value(an.getId().toString()))
                .andExpect(jsonPath("$.data.content[0].faceConsentStatus").value("WITHDRAWAL_REQUESTED"))
                .andExpect(jsonPath("$.data.content[0].canEnroll").value(false));
        mockMvc.perform(delete(PROFILE, an.getId()).header(HttpHeaders.AUTHORIZATION, token(hr)))
                .andExpect(status().isOk());
        listAn(true).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(0));
    }

    @Test
    void CS_9_migrationKeepsLegacyActiveProfilesAndShowsPriorHrRecordedConsent() throws Exception {
        jdbc.update("""
                insert into face_profiles
                    (employee_id, status, model, consent_version, consented_at, consent_recorded_by, enrolled_at)
                values (?, 'ACTIVE', 'buffalo_l', '2026-10', now(), ?, now())
                """, an.getId(), hr.getId());
        String migration = new ClassPathResource("db/migration/V20261129_4__face_consent_versions_and_records.sql")
                .getContentAsString(StandardCharsets.UTF_8);
        jdbc.execute(migration.substring(migration.indexOf("INSERT INTO face_consent_records")));

        listAn(false).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.content[0].faceConsentStatus").value("LEGACY"))
                .andExpect(jsonPath("$.data.content[0].canEnroll").value(false));
        self(employee).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("LEGACY"))
                .andExpect(jsonPath("$.data.canRequestWithdrawal").value(true));
        assertThat(recordOf(an.getId())).containsEntry("source", "HR_RECORDED")
                .containsEntry("legacy_version", "2026-10")
                .containsEntry("recorded_by_user_id", hr.getId())
                .containsEntry("policy_version", null);
    }

    private User account(Employee person, String role) {
        return employees.link(users.create(person.getWorkEmail(), UserStatus.ACTIVE, role), person);
    }

    private ResultActions self(User user) throws Exception {
        return mockMvc.perform(get(SELF).header(HttpHeaders.AUTHORIZATION, token(user)));
    }

    private ResultActions accept(User user, int version) throws Exception {
        return mockMvc.perform(post(SELF).header(HttpHeaders.AUTHORIZATION, token(user))
                .contentType(MediaType.APPLICATION_JSON).content("{\"version\":%d}".formatted(version)));
    }

    private ResultActions withdraw(User user) throws Exception {
        return mockMvc.perform(post(WITHDRAWAL).header(HttpHeaders.AUTHORIZATION, token(user)));
    }

    private ResultActions enroll(Employee person) throws Exception {
        return mockMvc.perform(enrollRequest(person));
    }

    private MockMultipartHttpServletRequestBuilder enrollRequest(Employee person) {
        return multipart(PROFILE, person.getId())
                .file(photo()).file(photo()).file(photo()).header(HttpHeaders.AUTHORIZATION, token(hr));
    }

    private ResultActions listAn(boolean pendingOnly) throws Exception {
        return mockMvc.perform(get("/api/face-profiles").param("keyword", "consent-an")
                .param("withdrawalRequested", Boolean.toString(pendingOnly))
                .header(HttpHeaders.AUTHORIZATION, token(hr)));
    }

    private Map<String, Object> recordOf(UUID employeeId) {
        return jdbc.queryForMap("select * from face_consent_records where employee_id = ?", employeeId);
    }

    private int recordCount(UUID employeeId) {
        return jdbc.queryForObject("select count(*) from face_consent_records where employee_id = ?", Integer.class,
                employeeId);
    }

    private String token(User user) {
        return tokens.bearer(user);
    }

    private static MockMultipartFile photo() {
        return new MockMultipartFile("photos", "photo.jpg", "image/jpeg", IMAGE);
    }
}
