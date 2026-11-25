package com.hrmworkforce.backend.modules.attendance;

import com.hrmworkforce.backend.infrastructure.storage.ObjectStorage;
import com.hrmworkforce.backend.modules.attendance.entity.AttendancePunch;
import com.hrmworkforce.backend.modules.attendance.enums.PunchSource;
import com.hrmworkforce.backend.modules.attendance.repository.AttendancePunchRepository;
import com.hrmworkforce.backend.modules.attendance.service.AttendancePhotoCleanupJob;
import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.file.enums.FilePurpose;
import com.hrmworkforce.backend.modules.file.service.FileService;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.support.AbstractFileStorageIntegrationTest;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class AttendancePhotoIntegrationTest extends AbstractFileStorageIntegrationTest {

    @Autowired
    private AttendancePhotoCleanupJob cleanup;
    @Autowired
    private AttendancePunchRepository punches;
    @Autowired
    private FileService files;
    @Autowired
    private ObjectStorage storage;
    @Autowired
    private TestEmployeeFactory employees;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private RoleRepository roles;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private EntityManager entityManager;

    private final LocalDate today = LocalDate.now(OrgConstants.BUSINESS_ZONE);
    private final UUID hanoi = UUID.randomUUID();
    private final UUID danang = UUID.randomUUID();
    private final UUID department = UUID.randomUUID();
    private final UUID team = UUID.randomUUID();
    private final List<String> objectKeys = new ArrayList<>();
    private Employee an;

    @BeforeEach
    void createEmployee() {
        an = employees.create("photo.an@test.com", department, team, hanoi);
    }

    @AfterEach
    void clearObjects() {
        objectKeys.forEach(storage::delete);
    }

    @Test
    void PH_1_expiredFirstAndLastPhotosAreDeletedAndPunchTimesArePreserved() {
        LocalDate expired = today.minusDays(91);
        var first = punch(an, expired, 8);
        var last = punch(an, expired, 17);
        var cutoff = punch(an, today.minusDays(90), 8);

        runCleanup();

        assertPhotoRemoved(first);
        assertPhotoRemoved(last);
        assertPhotoKept(cutoff);
    }

    @Test
    void PH_2_onlyFirstAndLastPhotosRemainForPastDay() {
        LocalDate yesterday = today.minusDays(1);
        var middle = punch(an, yesterday, 11);
        var last = punch(an, yesterday, 17);
        var first = punch(an, yesterday, 8);
        var lunch = punch(an, yesterday, 12);
        var afternoon = punch(an, yesterday, 13);

        runCleanup();

        assertPhotoKept(first);
        assertPhotoKept(last);
        List.of(middle, lunch, afternoon).forEach(this::assertPhotoRemoved);
    }

    @Test
    void PH_3_cleanupKeepsAllOfTodaysPhotos() {
        var first = punch(an, today, 8);
        var middle = punch(an, today, 11);
        var last = punch(an, today, 17);

        runCleanup();

        List.of(first, middle, last).forEach(this::assertPhotoKept);
    }

    @Test
    void PH_4_runningCleanupTwiceKeepsTheSameRowsAndObjects() {
        LocalDate yesterday = today.minusDays(1);
        var first = punch(an, yesterday, 8);
        var middle = punch(an, yesterday, 11);
        var last = punch(an, yesterday, 17);

        runCleanup();
        assertPhotoRemoved(middle);
        long cleanedVersion = punches.findById(middle.id()).orElseThrow().getVersion();

        runCleanup();
        assertPhotoRemoved(middle);
        assertThat(punches.findById(middle.id()).orElseThrow().getVersion()).isEqualTo(cleanedVersion);
        assertPhotoKept(first);
        assertPhotoKept(last);
    }

    @Test
    void PH_5_enrollmentPhotoIsKeptEvenIfAnExpiredPunchReferencesIt() {
        LocalDate expired = today.minusDays(91);
        var original = store(FilePurpose.FACE_ENROLLMENT, null);
        var enrollment = punch(an, expired, 8, original);
        var checkin = punch(an, expired, 17);

        runCleanup();

        assertPhotoRemoved(checkin);
        assertPhotoKept(enrollment);
    }

    @Test
    void PA_1_employeeCanSeeOwnPunchPhotoByEmployeeId() throws Exception {
        User self = account(an, RoleCodes.EMPLOYEE);
        var photo = punch(an, today, 8);

        punchList(self, an)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].photoFileId").value(photo.file().id().toString()));
        assertCanRead(self, photo);
    }

    @Test
    void PA_2_officeHrCanReadInScopeButCannotUseAdminRoleOrFileOwnershipToWidenScope() throws Exception {
        Employee em = employees.create("photo.em@test.com", null, danang);
        Employee ha = employees.create("photo.ha@test.com", null, hanoi);
        User hr = account(ha, RoleCodes.HR);
        var inScope = punch(an, today, 8);
        var outOfScope = punch(em, today, 8, store(FilePurpose.CHECKIN_PHOTO, hr.getId()));

        assertCanRead(hr, inScope);
        assertCannotRead(hr, outOfScope);
        punchList(hr, an).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].photoFileId").value(inScope.file().id().toString()));
        punchList(hr, em).andExpect(status().isForbidden());

        hr.addRole(roles.findByCode(RoleCodes.ADMIN).orElseThrow());
        entityManager.flush();
        assertCanRead(hr, inScope);
        assertCannotRead(hr, outOfScope);
        punchList(hr, em).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].photoFileId").doesNotExist());
    }

    @Test
    void PA_3_managerCanReadTeamPunchTimeButCannotReadItsPhoto() throws Exception {
        Employee binh = employees.create("photo.binh@test.com", department, team, hanoi);
        jdbc.update("update teams set lead_employee_id = ? where id = ?", binh.getId(), team);
        User manager = account(binh, RoleCodes.MANAGER);
        var photo = punch(an, today, 8);

        punchList(manager, an).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].id").value(photo.id().toString()))
                .andExpect(jsonPath("$.data.content[0].punchedAt").value(photo.punchedAt().toString()))
                .andExpect(jsonPath("$.data.content[0].photoFileId").doesNotExist());
        assertCannotRead(manager, photo);
    }

    @Test
    void PA_4_otherEmployeeCannotReadPunchPhoto() throws Exception {
        User other = account(employees.create("photo.other@test.com", null, hanoi), RoleCodes.EMPLOYEE);
        var photo = punch(an, today, 8);

        assertCannotRead(other, photo);
    }

    private void runCleanup() {
        cleanup.clean();
        entityManager.flush();
        entityManager.clear();
    }

    private void assertPhotoRemoved(PhotoPunch expected) {
        assertThat(reloadPunch(expected).getPhotoFileId()).isNull();
        assertThat(fileStatus(expected.file())).isEqualTo("DELETED");
        assertThat(storage.head(expected.file().objectKey())).isEmpty();
    }

    private void assertPhotoKept(PhotoPunch expected) {
        assertThat(reloadPunch(expected).getPhotoFileId()).isEqualTo(expected.file().id());
        assertThat(fileStatus(expected.file())).isEqualTo("ACTIVE");
        assertThat(storage.head(expected.file().objectKey())).isPresent();
    }

    private AttendancePunch reloadPunch(PhotoPunch expected) {
        AttendancePunch punch = punches.findById(expected.id()).orElseThrow();
        assertThat(punch.getPunchedAt()).isEqualTo(expected.punchedAt());
        return punch;
    }

    private String fileStatus(Photo file) {
        return jdbc.queryForObject("select status from stored_files where id = ?", String.class, file.id());
    }

    private User account(Employee employee, String role) {
        return employees.link(users.create(employee.getWorkEmail(), UserStatus.ACTIVE, role), employee);
    }

    private PhotoPunch punch(Employee employee, LocalDate day, int hour) {
        return punch(employee, day, hour, store(FilePurpose.CHECKIN_PHOTO, null));
    }

    private PhotoPunch punch(Employee employee, LocalDate day, int hour, Photo file) {
        Instant time = day.atTime(hour, 0).atZone(OrgConstants.BUSINESS_ZONE).toInstant();
        AttendancePunch punch = new AttendancePunch();
        punch.setEmployeeId(employee.getId());
        punch.setOfficeId(employee.getOfficeId());
        punch.setWorkDate(day);
        punch.setPunchedAt(time);
        punch.setSource(PunchSource.KIOSK);
        punch.setPhotoFileId(file.id());
        return new PhotoPunch(punches.saveAndFlush(punch).getId(), time, file);
    }

    private Photo store(FilePurpose purpose, UUID owner) {
        UUID id = files.store(purpose, new byte[]{1, 2, 3, 4}, "image/webp", owner).id();
        entityManager.flush();
        String key = jdbc.queryForObject("select object_key from stored_files where id = ?", String.class, id);
        objectKeys.add(key);
        return new Photo(id, key);
    }

    private ResultActions punchList(User user, Employee employee) throws Exception {
        return mockMvc.perform(get("/api/attendance-punches")
                .param("employeeId", employee.getId().toString())
                .param("from", today.toString())
                .param("to", today.toString())
                .header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)));
    }

    private void assertCanRead(User user, PhotoPunch photo) throws Exception {
        mockMvc.perform(get("/api/files/{id}", photo.file().id())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(photo.file().id().toString()));
        mockMvc.perform(get("/api/files/{id}/download-url", photo.file().id())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.url").isString());
    }

    private void assertCannotRead(User user, PhotoPunch photo) throws Exception {
        mockMvc.perform(get("/api/files/{id}", photo.file().id())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/files/{id}/download-url", photo.file().id())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)))
                .andExpect(status().isForbidden());
    }

    private record Photo(UUID id, String objectKey) {}

    private record PhotoPunch(UUID id, Instant punchedAt, Photo file) {}
}
