package com.hrmworkforce.backend.modules.attendance;

import com.hrmworkforce.backend.modules.attendance.security.KioskDeviceAuthenticationFilter;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.face.client.FaceEmbedding;
import com.hrmworkforce.backend.modules.face.client.FaceServiceClient;
import com.hrmworkforce.backend.modules.face.service.FaceGallery;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.RedisTestCleaner;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
    private static final String DEVICE_HEADER = KioskDeviceAuthenticationFilter.TOKEN_HEADER;
    private static final String OUTSIDE = "198.51.100.24";
    private static final String OFFICE_RANGE = "203.0.113.0/24";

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
    @Autowired
    private PolicySettings policies;
    @Autowired
    private RedisTestCleaner redis;
    @PersistenceContext
    private EntityManager entityManager;

    private String hrToken;
    private String anToken;
    private Employee an;
    private final UUID hanoi = UUID.randomUUID();
    private final UUID danang = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        gallery.invalidate();
        User hr = users.create("face.hr@test.com", UserStatus.ACTIVE, "HR");
        employees.link(hr, employees.create("face.hr@test.com", null, hanoi));
        hrToken = tokens.bearer(hr);

        an = employees.create("face.an@test.com", null, hanoi);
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
        policies.evict();
        redis.deleteByPattern("ratelimit:kiosk-pair:*");
    }

    @Test
    void KD_5_enrolledEmployeePunchRecordsDeviceAndRejectsDuplicates() throws Exception {
        enroll(AN_PHOTO, AN_PHOTO_2, AN_PHOTO)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.templates.length()").value(3));
        entityManager.flush();
        Float stored = jdbcTemplate.queryForObject(
                "select t.embedding[1] from face_templates t join face_profiles p on p.id = t.profile_id"
                        + " where p.employee_id = ? limit 1", Float.class, an.getId());
        assertThat(stored).isNotNull();
        gallery.invalidate();

        CreatedDevice device = createDevice(hanoi, hrToken);
        String token = deviceToken(device);
        kioskScan(AN_PHOTO, token, OUTSIDE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECORDED"))
                .andExpect(jsonPath("$.data.employee.id").value(an.getId().toString()))
                .andExpect(jsonPath("$.data.level").value("HIGH"))
                .andExpect(jsonPath("$.data.punch.source").value("KIOSK"))
                .andExpect(jsonPath("$.data.punch.kioskDeviceId").value(device.id().toString()))
                .andExpect(jsonPath("$.data.punch.photoFileId").doesNotExist());

        // Quét lại ngay: trong khoảng chặn trùng (2 phút) → không ghi thêm.
        kioskScan(AN_PHOTO, token, OUTSIDE).andExpect(jsonPath("$.data.status").value("DUPLICATE"));
        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject("select count(*) from attendance_punches where employee_id = ?",
                Integer.class, an.getId())).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("select kiosk_device_id from attendance_punches where employee_id = ?",
                UUID.class, an.getId())).isEqualTo(device.id());

        // Nhân viên xem lịch sử của mình.
        LocalDate today = LocalDate.now();
        mockMvc.perform(get("/api/attendance-punches")
                        .param("from", today.minusDays(1).toString()).param("to", today.plusDays(1).toString())
                        .header("Authorization", anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].employee.id").value(an.getId().toString()))
                .andExpect(jsonPath("$.data.content[0].kioskDeviceId").value(device.id().toString()))
                .andExpect(jsonPath("$.data.content[0].outsideNetwork").value(false));
    }

    @Test
    void strangerIsNotRecognizedAndNothingIsRecorded() throws Exception {
        enroll(AN_PHOTO, AN_PHOTO_2, AN_PHOTO).andExpect(status().isCreated());
        gallery.invalidate();

        kioskScan(STRANGER_PHOTO, deviceToken(createDevice(hanoi, hrToken)), OUTSIDE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("NOT_RECOGNIZED"))
                .andExpect(jsonPath("$.data.employee").doesNotExist());
        assertThat(jdbcTemplate.queryForObject("select count(*) from attendance_punches", Integer.class)).isZero();
    }

    @Test
    void enrollmentNeedsConsentAndConsistentPhotos() throws Exception {
        mockMvc.perform(enrollRequest(AN_PHOTO, AN_PHOTO_2, AN_PHOTO)
                        .header("Authorization", hrToken))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONSENT_REQUIRED"));

        enroll(AN_PHOTO, AN_PHOTO_2, STRANGER_PHOTO)
                .andExpect(status().isUnprocessableContent())
                .andExpect(jsonPath("$.code").value("FACE_ENROLL_INCONSISTENT"));
    }

    @Test
    void employeePunchesWithOwnFaceButNotWithSomeoneElses() throws Exception {
        enroll(AN_PHOTO, AN_PHOTO_2, AN_PHOTO).andExpect(status().isCreated());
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
    void KD_8_employeeAndHrJwtsCannotScanAndEmployeeCannotEnrollAnotherFace() throws Exception {
        mockMvc.perform(multipart("/api/kiosk/scans").file(image(AN_PHOTO)).header("Authorization", anToken))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(multipart("/api/kiosk/scans").file(image(AN_PHOTO)).header("Authorization", hrToken))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(enrollRequest(AN_PHOTO, AN_PHOTO_2, AN_PHOTO)
                        .header("Authorization", anToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(multipart("/api/kiosk/scans").file(image(AN_PHOTO)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/kiosk/scans/" + UUID.randomUUID() + "/confirmation")
                        .contentType("application/json").content("{\"accepted\":true}")
                        .header("Authorization", hrToken))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/kiosk/scans/" + UUID.randomUUID() + "/confirmation")
                        .contentType("application/json").content("{\"accepted\":true}")
                        .header(DEVICE_HEADER, deviceToken(createDevice(hanoi, hrToken))))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PUNCH_CONFIRMATION_NOT_FOUND"));
    }

    @Test
    void KD_1_validCodePairsWithoutAnEmployeeSession() throws Exception {
        CreatedDevice device = createDevice(hanoi, hrToken);
        assertThat(device.code()).matches("[A-Z2-9]{8}");
        assertThat(deviceToken(device)).matches("[A-Za-z0-9_-]{43}");
    }

    @Test
    void KD_2_pairingCodeCannotBeReused() throws Exception {
        CreatedDevice device = createDevice(hanoi, hrToken);
        deviceToken(device);

        pair(device.code()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("KIOSK_PAIRING_CODE_INVALID"));
    }

    @Test
    void KD_3_expiredCodeCannotPair() throws Exception {
        CreatedDevice device = createDevice(hanoi, hrToken);
        entityManager.flush();
        jdbcTemplate.update("update kiosk_devices set pairing_code_expires_at = now() - interval '1 minute' where id = ?",
                device.id());
        entityManager.clear();

        pair(device.code()).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("KIOSK_PAIRING_CODE_INVALID"));
    }

    @Test
    void KD_4_revokedTokenCannotScanOrConfirm() throws Exception {
        CreatedDevice device = createDevice(hanoi, hrToken);
        String token = deviceToken(device);
        mockMvc.perform(post("/api/kiosk/devices/{id}/revoke", device.id()).header("Authorization", hrToken))
                .andExpect(status().isOk());

        kioskScan(AN_PHOTO, token, OUTSIDE).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/kiosk/scans/{id}/confirmation", UUID.randomUUID())
                        .header(DEVICE_HEADER, token).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"accepted\":true}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void KD_6_employeeFromAnotherOfficeIsNotInTheKioskGallery() throws Exception {
        Employee em = employees.create("face.em@test.com", null, danang);
        User emUser = employees.link(users.create("face.em@test.com", UserStatus.ACTIVE, "EMPLOYEE"), em);
        acceptConsent(tokens.bearer(emUser));
        mockMvc.perform(enrollRequest(em, STRANGER_PHOTO, STRANGER_PHOTO, STRANGER_PHOTO)
                        .header("Authorization", companyHrToken()))
                .andExpect(status().isCreated());
        gallery.invalidate();

        kioskScan(STRANGER_PHOTO, deviceToken(createDevice(hanoi, hrToken)), OUTSIDE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("NOT_RECOGNIZED"))
                .andExpect(jsonPath("$.data.employee").doesNotExist());
        assertNoPunches();
    }

    @Test
    void KD_7_deviceTokenCannotAuthenticateOtherApis() throws Exception {
        String token = deviceToken(createDevice(hanoi, hrToken));
        mockMvc.perform(get("/api/employees").header(DEVICE_HEADER, token))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/kiosk/devices").header(DEVICE_HEADER, token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void KD_9_databaseOnlyStoresHashesAndListDoesNotExposeCredentials() throws Exception {
        CreatedDevice device = createDevice(hanoi, hrToken);
        entityManager.flush();
        assertThat(deviceSecrets(device.id()).get("pairing_code_hash").toString())
                .matches("[0-9a-f]{64}").isNotEqualTo(device.code());
        String token = deviceToken(device);
        entityManager.flush();

        Map<String, Object> secrets = deviceSecrets(device.id());
        assertThat(secrets.get("pairing_code_hash")).isNull();
        assertThat(secrets.get("token_hash").toString()).matches("[0-9a-f]{64}").isNotEqualTo(token);
        String listed = mockMvc.perform(get("/api/kiosk/devices").header("Authorization", hrToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].status").value("ACTIVE"))
                .andReturn().getResponse().getContentAsString();
        assertThat(listed).doesNotContain(token, device.code(), "token", "pairingCode", "hash");
    }

    @Test
    void KD_10_officeHrCannotRevokeOrManageAnotherOffice() throws Exception {
        employees.create("face.em@test.com", null, danang);
        String company = companyHrToken();
        CreatedDevice other = createDevice(danang, company);
        String token = deviceToken(other);
        mockMvc.perform(get("/api/kiosk/offices").header("Authorization", hrToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(hanoi.toString()));
        mockMvc.perform(post("/api/kiosk/devices/{id}/revoke", other.id()).header("Authorization", hrToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/kiosk/offices/{id}/ip-ranges", danang).header("Authorization", hrToken))
                .andExpect(status().isForbidden());
        kioskScan(AN_PHOTO, token, OUTSIDE).andExpect(status().isOk());
    }

    @Test
    void KD_11_renameChangesOnlyTheNameAndStaysInTheManagersOffice() throws Exception {
        CreatedDevice device = createDevice(hanoi, hrToken);
        mockMvc.perform(patch("/api/kiosk/devices/{id}", device.id()).header("Authorization", hrToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"  Kiosk sảnh tầng 1  \"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.name").value("Kiosk sảnh tầng 1"))
                .andExpect(jsonPath("$.data.status").value("UNPAIRED"));
        mockMvc.perform(patch("/api/kiosk/devices/{id}", device.id()).header("Authorization", hrToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"   \"}"))
                .andExpect(status().isBadRequest());
        // Mã ghép cũ vẫn dùng được: đổi tên không đụng thông tin xác thực.
        pair(device.code()).andExpect(status().isOk());

        employees.create("face.rename@test.com", null, danang);
        CreatedDevice other = createDevice(danang, companyHrToken());
        mockMvc.perform(patch("/api/kiosk/devices/{id}", other.id()).header("Authorization", hrToken)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Đổi tên trái phép\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void KD_12_onlyARevokedDeviceCanBeDeletedAndItsPunchesAreKept() throws Exception {
        enroll(AN_PHOTO, AN_PHOTO_2, AN_PHOTO).andExpect(status().isCreated());
        entityManager.flush();
        gallery.invalidate();
        CreatedDevice device = createDevice(hanoi, hrToken);
        String token = deviceToken(device);
        kioskScan(AN_PHOTO, token, OUTSIDE).andExpect(jsonPath("$.data.status").value("RECORDED"));
        entityManager.flush();
        long punches = jdbcTemplate.queryForObject(
                "select count(*) from attendance_punches where kiosk_device_id = ?", Long.class, device.id());
        assertThat(punches).isPositive();

        mockMvc.perform(delete("/api/kiosk/devices/{id}", device.id()).header("Authorization", hrToken))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("KIOSK_DEVICE_NOT_REVOKED"));
        mockMvc.perform(post("/api/kiosk/devices/{id}/revoke", device.id()).header("Authorization", hrToken))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/kiosk/devices/{id}", device.id()).header("Authorization", hrToken))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/kiosk/devices").header("Authorization", hrToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
        assertThat(jdbcTemplate.queryForObject("select count(*) from attendance_punches where kiosk_device_id = ?",
                Long.class, device.id())).isEqualTo(punches);
        mockMvc.perform(delete("/api/kiosk/devices/{id}", device.id()).header("Authorization", hrToken))
                .andExpect(status().isNotFound());
        mockMvc.perform(post("/api/kiosk/devices/{id}/pairing-code", device.id()).header("Authorization", hrToken))
                .andExpect(status().isNotFound());
        kioskScan(AN_PHOTO, token, OUTSIDE).andExpect(status().isUnauthorized());
    }

    @Test
    void KD_13_officeOptionsIncludeTheAddress() throws Exception {
        jdbcTemplate.update("update offices set address = '12 Duy Tân, Cầu Giấy' where id = ?", hanoi);
        mockMvc.perform(get("/api/kiosk/offices").header("Authorization", hrToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].address").value("12 Duy Tân, Cầu Giấy"));
    }

    @Test
    void currentNetworkShowsTheCallerIpAndIgnoresAForgedHeader() throws Exception {
        mockMvc.perform(get("/api/kiosk/current-network").header("Authorization", hrToken)
                        .header("X-Forwarded-For", "198.51.100.1").header("X-Client-Ip", "198.51.100.1")
                        .with(r -> {
                            r.setRemoteAddr("203.0.113.7");
                            return r;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ip").value("203.0.113.7"))
                .andExpect(jsonPath("$.data.cidr").value("203.0.113.7/32"));
        mockMvc.perform(get("/api/kiosk/current-network")).andExpect(status().isUnauthorized());
    }

    @Test
    void pairingIsRateLimitedEvenForMalformedCodes() throws Exception {
        for (int i = 0; i < 10; i++) {
            pair("bad").andExpect(status().isBadRequest());
        }
        pair("bad").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
    }

    @Test
    void reissuingAPairingCodeImmediatelyInvalidatesExistingCredentials() throws Exception {
        CreatedDevice device = createDevice(hanoi, hrToken);
        String token = deviceToken(device);
        String newCode = dataField(mockMvc.perform(post("/api/kiosk/devices/{id}/pairing-code", device.id())
                        .header("Authorization", hrToken)).andExpect(status().isOk()), "pairingCode");
        kioskScan(AN_PHOTO, token, OUTSIDE).andExpect(status().isUnauthorized());
        pair(newCode).andExpect(status().isOk()).andExpect(jsonPath("$.data.token").isString());
    }

    @Test
    void IP_1_enforceBlocksOutsideNetworkAndIgnoresRawForwardedHeader() throws Exception {
        setIpMode("ENFORCE");
        addRange(OFFICE_RANGE).andExpect(status().isCreated());
        String token = deviceToken(createDevice(hanoi, hrToken));

        mockMvc.perform(multipart("/api/kiosk/scans").file(image(AN_PHOTO)).header(DEVICE_HEADER, token)
                        .header("X-Forwarded-For", "203.0.113.40").header("X-Client-Ip", "203.0.113.40").with(request -> {
                            request.setRemoteAddr(OUTSIDE);
                            return request;
                        }))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("KIOSK_OUTSIDE_OFFICE_NETWORK"));
        assertNoPunches();
    }

    @Test
    void IP_2_defaultAuditRecordsAndFlagsAnOutsidePunch() throws Exception {
        addRange(OFFICE_RANGE).andExpect(status().isCreated());
        assertNetworkFlag(OUTSIDE, true);
    }

    @Test
    void IP_3_enforceAcceptsAnIpv6AddressWithinTheRange() throws Exception {
        setIpMode("ENFORCE");
        addRange("2001:db8:42::/48").andExpect(status().isCreated());
        assertNetworkFlag("2001:db8:42::31", false);
    }

    @Test
    // Rà soát A1 #7: ENFORCE mà văn phòng chưa khai dải IP thì chặn, không cho chấm tự do.
    void IP_4_enforceBlocksWhenOfficeHasNoRanges() throws Exception {
        setIpMode("ENFORCE");
        String token = deviceToken(createDevice(hanoi, hrToken));

        mockMvc.perform(multipart("/api/kiosk/scans").file(image(AN_PHOTO)).header(DEVICE_HEADER, token)
                        .with(request -> {
                            request.setRemoteAddr(OUTSIDE);
                            return request;
                        }))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("KIOSK_OFFICE_NETWORK_NOT_CONFIGURED"));
        assertNoPunches();
    }

    @Test
    void IP_5_offBypassesConfiguredRanges() throws Exception {
        setIpMode("OFF");
        addRange(OFFICE_RANGE).andExpect(status().isCreated());
        assertNetworkFlag(OUTSIDE, false);
    }

    @Test
    void IP_6_personalPunchWorksOutsideOfficeEvenWhenEnforcing() throws Exception {
        setIpMode("ENFORCE");
        addRange(OFFICE_RANGE).andExpect(status().isCreated());
        enrollAn();

        mockMvc.perform(multipart("/api/attendance-punches/me").file(image(AN_PHOTO))
                        .header("Authorization", anToken).with(request -> {
                            request.setRemoteAddr(OUTSIDE);
                            return request;
                        }))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECORDED"))
                .andExpect(jsonPath("$.data.punch.source").value("WEB"))
                .andExpect(jsonPath("$.data.punch.outsideNetwork").value(false))
                .andExpect(jsonPath("$.data.punch.kioskDeviceId").doesNotExist());
    }

    @Test
    void scopedHrCanAddListAndDeleteCidrsAndGetsExplicitValidationErrors() throws Exception {
        addRange("not-an-address/24").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("KIOSK_CIDR_INVALID"));
        addRange("203.0.113.42/24").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("KIOSK_CIDR_INVALID"));
        UUID id = UUID.fromString(dataField(addRange(OFFICE_RANGE).andExpect(status().isCreated()), "id"));
        addRange(OFFICE_RANGE).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("KIOSK_CIDR_DUPLICATE"));
        mockMvc.perform(get("/api/kiosk/offices/{id}/ip-ranges", hanoi).header("Authorization", hrToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].cidr").value(OFFICE_RANGE));
        mockMvc.perform(delete("/api/kiosk/offices/{office}/ip-ranges/{id}", hanoi, id)
                        .header("Authorization", hrToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/kiosk/offices/{id}/ip-ranges", hanoi).header("Authorization", hrToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(0));
    }

    private ResultActions enroll(byte[]... photos) throws Exception {
        acceptConsent(anToken);
        return mockMvc.perform(enrollRequest(photos).header("Authorization", hrToken));
    }

    private void acceptConsent(String token) throws Exception {
        Integer version = jdbcTemplate.queryForObject("select max(version) from face_consent_versions", Integer.class);
        mockMvc.perform(post("/api/face-consents/me").contentType("application/json")
                        .content("{\"version\":%d}".formatted(version)).header("Authorization", token))
                .andExpect(status().isOk());
    }

    private MockMultipartHttpServletRequestBuilder enrollRequest(byte[]... photos) {
        return enrollRequest(an, photos);
    }

    private MockMultipartHttpServletRequestBuilder enrollRequest(Employee employee, byte[]... photos) {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/face-profiles/" + employee.getId());
        for (byte[] photo : photos) {
            request.file(new MockMultipartFile("photos", "photo.jpg", "image/jpeg", photo));
        }
        return request;
    }

    private ResultActions kioskScan(byte[] photo, String token, String ip) throws Exception {
        return mockMvc.perform(multipart("/api/kiosk/scans").file(image(photo)).header(DEVICE_HEADER, token)
                .with(request -> {
                    request.setRemoteAddr(ip);
                    return request;
                }));
    }

    private CreatedDevice createDevice(UUID officeId, String managerToken) throws Exception {
        String body = mockMvc.perform(post("/api/kiosk/devices").header("Authorization", managerToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"Kiosk\",\"officeId\":\"%s\"}".formatted(officeId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.device.status").value("UNPAIRED"))
                .andExpect(jsonPath("$.data.expiresAt").isString())
                .andReturn().getResponse().getContentAsString();
        return new CreatedDevice(UUID.fromString(JsonPath.read(body, "$.data.device.id")),
                JsonPath.read(body, "$.data.pairingCode"));
    }

    private ResultActions pair(String code) throws Exception {
        return mockMvc.perform(post("/api/kiosk/pair").contentType(MediaType.APPLICATION_JSON)
                .content("{\"code\":\"%s\"}".formatted(code)));
    }

    private String deviceToken(CreatedDevice device) throws Exception {
        return dataField(pair(device.code()).andExpect(status().isOk())
                .andExpect(header().exists("Cache-Control")), "token");
    }

    private String companyHrToken() {
        return tokens.bearer(users.createCompanyHr("face.company-hr@test.com"));
    }

    private Map<String, Object> deviceSecrets(UUID deviceId) {
        return jdbcTemplate.queryForMap("select pairing_code_hash, token_hash from kiosk_devices where id = ?", deviceId);
    }

    private void setIpMode(String mode) {
        jdbcTemplate.update("update policy_values set value = ? where policy_key = 'attendance.ip_check_mode'", mode);
        policies.evict();
    }

    private ResultActions addRange(String cidr) throws Exception {
        return mockMvc.perform(post("/api/kiosk/offices/{id}/ip-ranges", hanoi).header("Authorization", hrToken)
                .contentType(MediaType.APPLICATION_JSON).content("{\"cidr\":\"%s\"}".formatted(cidr)));
    }

    private void enrollAn() throws Exception {
        enroll(AN_PHOTO, AN_PHOTO_2, AN_PHOTO).andExpect(status().isCreated());
        gallery.invalidate();
    }

    private void assertNetworkFlag(String ip, boolean outsideNetwork) throws Exception {
        enrollAn();
        kioskScan(AN_PHOTO, deviceToken(createDevice(hanoi, hrToken)), ip)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RECORDED"))
                .andExpect(jsonPath("$.data.punch.outsideNetwork").value(outsideNetwork));
        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject("select outside_network from attendance_punches where employee_id = ?",
                Boolean.class, an.getId())).isEqualTo(outsideNetwork);
    }

    private void assertNoPunches() {
        entityManager.flush();
        assertThat(jdbcTemplate.queryForObject("select count(*) from attendance_punches", Integer.class)).isZero();
    }

    private static String dataField(ResultActions action, String field) throws Exception {
        return JsonPath.read(action.andReturn().getResponse().getContentAsString(), "$.data." + field);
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

    private record CreatedDevice(UUID id, String code) {
    }
}
