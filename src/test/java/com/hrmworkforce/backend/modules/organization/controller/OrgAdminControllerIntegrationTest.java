package com.hrmworkforce.backend.modules.organization.controller;

import com.jayway.jsonpath.JsonPath;
import jakarta.persistence.EntityManager;
import com.hrmworkforce.backend.modules.organization.service.OrgMockData;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CRUD văn phòng, phòng ban, team, chức vụ: quyền, kiểm tra dữ liệu, luật ngừng dùng, audit.
 */
@Transactional
class OrgAdminControllerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private OrgQueryService orgQueryService;

    private String hr;
    private String admin;
    private String employee;

    @BeforeEach
    void setUp() {
        hr = tokens.bearer(users.create("org.hr@test.com", UserStatus.ACTIVE, RoleCodes.HR));
        admin = tokens.bearer(users.create("org.admin@test.com", UserStatus.ACTIVE, RoleCodes.ADMIN));
        employee = tokens.bearer(users.create("org.employee@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE));
    }

    // ===== Quyền =====

    @Test
    void everyAuthenticatedUserCanReadButOnlyOrgManagersCanWrite() throws Exception {
        UUID officeId = createOffice(hr, "HN1", null).andExpect(status().isCreated()).andReturnId();

        mockMvc.perform(get("/api/offices").header(HttpHeaders.AUTHORIZATION, employee))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code", hasItem("HN1")));
        mockMvc.perform(get("/api/offices/" + officeId).header(HttpHeaders.AUTHORIZATION, employee))
                .andExpect(status().isOk());

        createOffice(employee, "HN2", null).andExpect(status().isForbidden());
        send(put("/api/offices/" + officeId), employee, officeJson("HN1", "Renamed", null))
                .andExpect(status().isForbidden());
        mockMvc.perform(post("/api/offices/" + officeId + "/deactivate").header(HttpHeaders.AUTHORIZATION, employee))
                .andExpect(status().isForbidden());
        send(post("/api/departments"), employee, codeNameJson("PTPM", "Phát triển phần mềm"))
                .andExpect(status().isForbidden());
        send(post("/api/positions"), employee, codeNameJson("DEV", "Developer"))
                .andExpect(status().isForbidden());

        createOffice(admin, "HN2", null).andExpect(status().isCreated());
    }

    @Test
    void anonymousCannotRead() throws Exception {
        mockMvc.perform(get("/api/teams")).andExpect(status().isUnauthorized());
    }

    // ===== Văn phòng =====

    @Test
    void createOfficeDefaultsTimezoneAndRecordsAudit() throws Exception {
        UUID id = createOffice(hr, "DN", "{\"code\": \"DN\", \"name\": \" Đà Nẵng \", \"city\": \"Đà Nẵng\", "
                + "\"minWageRegion\": \"II\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.name").value("Đà Nẵng"))
                .andExpect(jsonPath("$.data.timezone").value("Asia/Ho_Chi_Minh"))
                .andExpect(jsonPath("$.data.minWageRegion").value("II"))
                .andExpect(jsonPath("$.data.active").value(true))
                .andReturnId();

        Map<String, Object> audit = audit().queryForMap(
                "select action, target_type, target_label, actor_email from audit_logs where target_id = ?",
                id.toString());
        assertThat(audit).containsEntry("action", "ORG_UNIT_CREATED").containsEntry("target_type", "OFFICE")
                .containsEntry("target_label", "DN").containsEntry("actor_email", "org.hr@test.com");
    }

    @Test
    void rejectsDuplicateCodeInvalidCodeAndUnknownTimezone() throws Exception {
        createOffice(hr, "hcm", null)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.code").value("HCM")); // chữ thường được viết hoa khi lưu

        createOffice(hr, "HCM", null)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORG_CODE_EXISTS"));
        createOffice(hr, "hcm 2", null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        createOffice(hr, "VINH", "{\"code\": \"VINH\", \"name\": \"Vinh\", \"timezone\": \"Mars/Olympus\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TIMEZONE"));
        // Độ lệch cố định không theo được giờ mùa hè: chỉ nhận tên vùng IANA
        createOffice(hr, "VINH", "{\"code\": \"VINH\", \"name\": \"Vinh\", \"timezone\": \"+07:00\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_TIMEZONE"));
        createOffice(hr, "VINH", "{\"code\": \"VINH\", \"name\": \"Vinh\", \"minWageRegion\": \"V\"}")
                .andExpect(status().isBadRequest());
    }

    @Test
    void updateOfficeKeepsCodeUniqueAndAuditsBeforeAfter() throws Exception {
        UUID hn1 = createOffice(hr, "HN1", null).andReturnId();
        createOffice(hr, "HN2", null).andExpect(status().isCreated());

        send(put("/api/offices/" + hn1), hr, officeJson("HN2", "Hà Nội 1", null))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ORG_CODE_EXISTS"));
        send(put("/api/offices/" + hn1), hr, officeJson("HN1", "Hà Nội Cầu Giấy", "Asia/Bangkok"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Hà Nội Cầu Giấy"))
                .andExpect(jsonPath("$.data.timezone").value("Asia/Bangkok"));

        Map<String, Object> names = audit().queryForMap("""
                select metadata #>> '{before,name}' as before, metadata #>> '{after,name}' as after
                from audit_logs where target_id = ? and action = 'ORG_UNIT_UPDATED'
                """, hn1.toString());
        assertThat(names).containsEntry("before", "Office HN1").containsEntry("after", "Hà Nội Cầu Giấy");
    }

    @Test
    void deactivateAndActivateOfficeAreIdempotentAndHiddenFromDefaultList() throws Exception {
        UUID id = createOffice(hr, "HP", null).andReturnId();

        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/offices/" + id + "/deactivate").header(HttpHeaders.AUTHORIZATION, hr))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.active").value(false));
        }
        assertThat(audit().queryForObject(
                "select count(*) from audit_logs where target_id = ? and action = 'ORG_UNIT_DEACTIVATED'",
                Integer.class, id.toString())).isEqualTo(1);

        // Mặc định chỉ đơn vị đang dùng (ô chọn không hiện đơn vị đã ngừng dùng)
        mockMvc.perform(get("/api/offices").header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(jsonPath("$.data[*].code", not(hasItem("HP"))));
        mockMvc.perform(get("/api/offices?includeInactive=true").header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(jsonPath("$.data[?(@.code == 'HP')].active", contains(false)));

        mockMvc.perform(post("/api/offices/" + id + "/activate").header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(true));
    }

    @Test
    void unknownIdIsNotFound() throws Exception {
        for (String path : List.of("offices", "departments", "teams", "positions")) {
            mockMvc.perform(get("/api/" + path + "/" + UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, hr))
                    .andExpect(status().isNotFound())
                    .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
        }
    }

    // ===== Phòng ban + team =====

    @Test
    void teamsBelongToAnActiveDepartmentAndAreListedWithIt() throws Exception {
        UUID ptpm = createDepartment("PTPM");
        UUID hcns = createDepartment("HCNS");
        UUID backend = createTeam("BACKEND", ptpm).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.departmentCode").value("PTPM"))
                .andExpect(jsonPath("$.data.leadEmployeeId").doesNotExist())
                .andReturnId();
        createTeam("QA", ptpm).andExpect(status().isCreated());
        createTeam("RECRUIT", hcns).andExpect(status().isCreated());

        mockMvc.perform(get("/api/teams?departmentId=" + ptpm).header(HttpHeaders.AUTHORIZATION, employee))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].code", contains("BACKEND", "QA")))
                .andExpect(jsonPath("$.data[0].departmentName").value("Department PTPM"));

        createTeam("MOBILE", UUID.randomUUID())
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_NOT_FOUND"));
        send(put("/api/teams/" + backend), hr, teamJson("BACKEND", hcns))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TEAM_DEPARTMENT_IMMUTABLE"));
        send(put("/api/teams/" + backend), hr, teamJson("BE", ptpm))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("BE"));
    }

    @Test
    void departmentWithActiveTeamsCannotBeDeactivated() throws Exception {
        UUID ptpm = createDepartment("PTPM");
        UUID backend = createTeam("BACKEND", ptpm).andReturnId();

        mockMvc.perform(post("/api/departments/" + ptpm + "/deactivate").header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_HAS_ACTIVE_TEAMS"));

        mockMvc.perform(post("/api/teams/" + backend + "/deactivate").header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/departments/" + ptpm + "/deactivate").header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false));

        // Phòng đã ngừng dùng: không tạo team mới, không dùng lại team cũ
        createTeam("QA", ptpm)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_INACTIVE"));
        mockMvc.perform(post("/api/teams/" + backend + "/activate").header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("DEPARTMENT_INACTIVE"));

        assertThat(audit().queryForObject(
                "select metadata->>'kind' from audit_logs where target_id = ? and action = 'ORG_UNIT_DEACTIVATED'",
                String.class, ptpm.toString())).isEqualTo("DEPARTMENT");
    }

    // ===== Chức vụ =====

    @Test
    void positionCrud() throws Exception {
        UUID dev = idOf(send(post("/api/positions"), hr, codeNameJson("DEV", "Developer"))
                .andExpect(status().isCreated()));
        send(post("/api/positions"), hr, codeNameJson("DEV", "Developer 2"))
                .andExpect(status().isConflict());
        send(put("/api/positions/" + dev), hr, codeNameJson("DEV", "Software Developer"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Software Developer"));
        mockMvc.perform(post("/api/positions/" + dev + "/deactivate").header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(jsonPath("$.data.active").value(false));
        mockMvc.perform(get("/api/positions?includeInactive=true").header(HttpHeaders.AUTHORIZATION, employee))
                .andExpect(jsonPath("$.data[*].code", hasItem("DEV")));
    }

    // ===== Liên kết với OrgQueryService và ràng buộc ở database =====

    @Test
    void unitsCreatedThroughTheApiExistForOrgQueryServiceUntilDeactivated() throws Exception {
        UUID office = createOffice(hr, "QN", null).andReturnId();
        UUID department = createDepartment("PTPM");
        UUID team = createTeam("BACKEND", department).andReturnId();
        UUID position = idOf(send(post("/api/positions"), hr, codeNameJson("DEV", "Developer")));

        assertThat(orgQueryService.officeExists(office)).isTrue();
        assertThat(orgQueryService.departmentExists(department)).isTrue();
        assertThat(orgQueryService.teamExists(team)).isTrue();
        assertThat(orgQueryService.positionExists(position)).isTrue();
        // Công ty mẫu của bản giả lập vẫn được công nhận (người đang thử bằng id giả lập không bị ảnh hưởng)
        assertThat(orgQueryService.officeExists(OrgMockData.OFFICE_HN)).isTrue();

        mockMvc.perform(post("/api/offices/" + office + "/deactivate").header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/teams/" + team + "/deactivate").header(HttpHeaders.AUTHORIZATION, hr))
                .andExpect(status().isOk());
        assertThat(orgQueryService.officeExists(office)).isFalse();
        assertThat(orgQueryService.teamExists(team)).isFalse();
        assertThat(orgQueryService.officeExists(UUID.randomUUID())).isFalse();
    }

    /** Seed ghi thẳng bằng SQL cũng phải đúng định dạng, nếu không API sẽ không sửa được đơn vị đó. */
    @Test
    void databaseRejectsMalformedCodeWrittenDirectly() {
        // Một câu lỗi mỗi test: sau lỗi, Postgres hủy cả transaction của test
        assertThatThrownBy(() -> jdbcTemplate.update(
                "insert into departments (code, name) values ('ptpm', 'Phòng PTPM')"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void databaseRejectsBlankNameWrittenDirectly() {
        assertThatThrownBy(() -> jdbcTemplate.update("insert into positions (code, name) values ('DEV', '   ')"))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    // ===== Helpers =====

    private IdResultActions createOffice(String token, String code, String json) throws Exception {
        String body = json != null ? json : officeJson(code, "Office " + code, null);
        return new IdResultActions(send(post("/api/offices"), token, body));
    }

    private UUID createDepartment(String code) throws Exception {
        return idOf(send(post("/api/departments"), hr, codeNameJson(code, "Department " + code))
                .andExpect(status().isCreated()));
    }

    private IdResultActions createTeam(String code, UUID departmentId) throws Exception {
        return new IdResultActions(send(post("/api/teams"), hr, teamJson(code, departmentId)));
    }

    private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
                               String token, String json) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, token)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String officeJson(String code, String name, String timezone) {
        return "{\"code\": \"" + code + "\", \"name\": \"" + name + "\""
                + (timezone == null ? "" : ", \"timezone\": \"" + timezone + "\"") + "}";
    }

    private static String codeNameJson(String code, String name) {
        return "{\"code\": \"" + code + "\", \"name\": \"" + name + "\"}";
    }

    private static String teamJson(String code, UUID departmentId) {
        return "{\"code\": \"" + code + "\", \"name\": \"Team " + code + "\", \"departmentId\": \"" + departmentId + "\"}";
    }

    /** Audit ghi qua JPA trong transaction của test: flush trước khi đọc bằng JDBC. */
    private JdbcTemplate audit() {
        entityManager.flush();
        return jdbcTemplate;
    }

    private UUID idOf(ResultActions result) throws Exception {
        String id = JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.data.id");
        return UUID.fromString(id);
    }

    /** ResultActions kèm lấy id của bản ghi vừa tạo, để viết andExpect(...).andReturnId() liền một chuỗi. */
    private final class IdResultActions {

        private final ResultActions delegate;

        IdResultActions(ResultActions delegate) {
            this.delegate = delegate;
        }

        IdResultActions andExpect(org.springframework.test.web.servlet.ResultMatcher matcher) throws Exception {
            delegate.andExpect(matcher);
            return this;
        }

        UUID andReturnId() throws Exception {
            return idOf(delegate);
        }
    }
}
