package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.employee.service.EmployeeAvatarService;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.project.dto.AllocationView;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.event.ProjectDetailsChangedEvent;
import com.hrmworkforce.backend.modules.project.event.ProjectManagerChangedEvent;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.service.AllocationQueryService;
import com.hrmworkforce.backend.modules.project.service.ProjectAccessService;
import com.hrmworkforce.backend.modules.project.service.ProjectQueryService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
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
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasKey;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Dự án và thành viên (3.1 + 3.2).
 * <p>
 * Công ty mẫu: Thành là giám đốc (Ban Giám đốc). Phòng PTPM: trưởng phòng Chi, team Backend có trưởng team Bình và An.
 * Phòng Kinh doanh: trưởng phòng Minh, nhân viên Lan (PM các dự án trong test), Dũng. Hà là HR. Admin không có hồ sơ.
 */
@Transactional
@RecordApplicationEvents
class ProjectIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private OrgTestData org;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestEmployeeFactory employeeFactory;
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private ProjectMemberRepository memberRepository;
    @Autowired
    private ProjectQueryService projectQueryService;
    @Autowired
    private ProjectAccessService projectAccessService;
    @Autowired
    private AllocationQueryService allocationQueryService;
    @Autowired
    private OrgQueryService orgQueryService;
    @Autowired
    private ApplicationEvents events;
    @Autowired
    private Clock clock;
    /** Link ảnh hồ sơ: giả lập (mặc định không ai có ảnh), không cần kho file. */
    @MockitoBean
    private EmployeeAvatarService avatars;

    private UUID hn;
    private UUID dn;
    private UUID ptpm;
    private UUID sales;
    private UUID thanh;
    private UUID chi;
    private UUID binh;
    private UUID an;
    private UUID minh;
    private UUID lan;
    private UUID dung;
    private UUID ha;

    private String thanhToken;
    private String chiToken;
    private String binhToken;
    private String anToken;
    private String minhToken;
    private String lanToken;
    private String dungToken;
    private String hrToken;
    private String adminToken;

    private LocalDate today;

    @BeforeEach
    void setUp() {
        today = LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
        hn = org.office("HN");
        dn = org.office("DN");
        UUID board = org.department("BGD", true);
        ptpm = org.department("PTPM", false);
        sales = org.department("SALES", false);
        UUID backend = org.team("BACKEND", ptpm);
        thanh = org.employee("Thanh", hn, board, null);
        chi = org.employee("Chi", hn, ptpm, null);
        binh = org.employee("Binh", hn, ptpm, backend);
        an = org.employee("An", hn, ptpm, backend);
        minh = org.employee("Minh", hn, sales, null);
        lan = org.employee("Lan", dn, sales, null);
        dung = org.employee("Dung", dn, sales, null);
        ha = org.employee("Ha", hn, sales, null);
        org.head(board, thanh);
        org.head(ptpm, chi);
        org.head(sales, minh);
        org.lead(backend, binh);

        thanhToken = token("thanh@project.test", RoleCodes.MANAGER, thanh);
        chiToken = token("chi@project.test", RoleCodes.MANAGER, chi);
        binhToken = token("binh@project.test", RoleCodes.MANAGER, binh);
        anToken = token("an@project.test", RoleCodes.EMPLOYEE, an);
        minhToken = token("minh@project.test", RoleCodes.MANAGER, minh);
        lanToken = token("lan@project.test", RoleCodes.EMPLOYEE, lan);
        dungToken = token("dung@project.test", RoleCodes.EMPLOYEE, dung);
        hrToken = token("ha@project.test", RoleCodes.HR, ha);
        adminToken = tokens.bearer(users.create("admin@project.test", UserStatus.ACTIVE, RoleCodes.ADMIN));
    }

    // ===== Ai tạo dự án =====

    @Test
    void departmentHeadCreatesProjectsForOwnDepartmentOnly() throws Exception {
        send(post("/api/projects"), chiToken, createJson("hrm", ptpm, lan, 50))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.code").value("HRM"))
                .andExpect(jsonPath("$.data.ownerDepartment.code").value("PTPM"))
                .andExpect(jsonPath("$.data.office.code").value("HN"))
                .andExpect(jsonPath("$.data.pm.id").value(lan.toString()))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.memberCount").value(1))
                .andExpect(jsonPath("$.data.can.manageSettings").value(true));

        send(post("/api/projects"), chiToken, createJson("OTHER", sales, lan, 50))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PROJECT_CREATE_FORBIDDEN"));

        assertThat(audit().queryForObject(
                "select count(*) from audit_logs where action = 'PROJECT_CREATED' and target_label = 'HRM'",
                Integer.class)).isEqualTo(1);
        assertThat(events.stream(ProjectManagerChangedEvent.class).map(ProjectManagerChangedEvent::newEmployeeId))
                .containsExactly(lan);
    }

    @Test
    void directorCreatesForAnyDepartment() throws Exception {
        send(post("/api/projects"), thanhToken, createJson("SALES1", sales, lan, 50))
                .andExpect(status().isCreated());
        mockMvc.perform(get("/api/projects/create-scope").header(HttpHeaders.AUTHORIZATION, thanhToken))
                .andExpect(jsonPath("$.data.allDepartments").value(true));
        mockMvc.perform(get("/api/projects/create-scope").header(HttpHeaders.AUTHORIZATION, chiToken))
                .andExpect(jsonPath("$.data.allDepartments").value(false))
                .andExpect(jsonPath("$.data.departmentIds[0]").value(ptpm.toString()));
    }

    @Test
    void hrTeamLeadAndEmployeeCannotCreateButAdminCanAsFallback() throws Exception {
        for (String token : List.of(hrToken, binhToken, anToken)) {
            send(post("/api/projects"), token, createJson("HRM", ptpm, lan, 50))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("PROJECT_CREATE_FORBIDDEN"));
        }
        mockMvc.perform(get("/api/projects/create-scope").header(HttpHeaders.AUTHORIZATION, hrToken))
                .andExpect(jsonPath("$.data.allDepartments").value(false))
                .andExpect(jsonPath("$.data.departmentIds.length()").value(0));

        send(post("/api/projects"), adminToken, createJson("HRM", ptpm, lan, 50)).andExpect(status().isCreated());
    }

    @Test
    void createValidatesInput() throws Exception {
        createProject("HRM", ptpm, lan);

        send(post("/api/projects"), chiToken, createJson("hrm", ptpm, lan, 50))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROJECT_CODE_EXISTS"));
        send(post("/api/projects"), chiToken, createJson("1BAD", ptpm, lan, 50))
                .andExpect(status().isBadRequest());
        send(post("/api/projects"), chiToken, createJson("NOPE", ptpm, UUID.randomUUID(), 50))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROJECT_EMPLOYEE_INVALID"));
        send(post("/api/projects"), chiToken, createJson("NODEPT", UUID.randomUUID(), lan, 50))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROJECT_DEPARTMENT_INVALID"));

        org.status(dung, EmployeeStatus.ON_LEAVE);
        send(post("/api/projects"), chiToken, createJson("AWAY", ptpm, dung, 50))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROJECT_EMPLOYEE_NOT_ACTIVE"));

        String backwards = """
                {"code": "BACK", "name": "Back", "type": "INTERNAL", "billable": false,
                 "ownerDepartmentId": "%s", "officeId": "%s", "pmEmployeeId": "%s", "pmAllocationPercent": 50,
                 "startDate": "2026-12-01", "endDate": "2026-11-01"}
                """.formatted(ptpm, hn, lan);
        send(post("/api/projects"), chiToken, backwards)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PROJECT_DATE_RANGE_INVALID"));
    }

    // ===== PM sửa dự án =====

    @Test
    void pmEditsDetailsWithoutApprovalAndTheHeadIsNotified() throws Exception {
        UUID project = createProject("HRM", ptpm, lan);

        send(put("/api/projects/" + project), lanToken, updateJson("New name", today.minusDays(10), null, version(project)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("New name"))
                .andExpect(jsonPath("$.data.myRole").value("PM"))
                .andExpect(jsonPath("$.data.can.editDetails").value(true))
                .andExpect(jsonPath("$.data.can.manageSettings").value(false))
                .andExpect(jsonPath("$.data.can.close").value(false));

        assertThat(events.stream(ProjectDetailsChangedEvent.class).toList())
                .singleElement()
                .satisfies(event -> {
                    assertThat(event.ownerDepartmentId()).isEqualTo(ptpm);
                    assertThat(event.changedByEmployeeId()).isEqualTo(lan);
                });
        assertThat(audit().queryForObject(
                "select count(*) from audit_logs where action = 'PROJECT_UPDATED' and target_label = 'HRM'",
                Integer.class)).isEqualTo(1);
    }

    @Test
    void pmCannotChangeTheFourThingsOfTheHead() throws Exception {
        UUID project = createProject("HRM", ptpm, lan);

        send(put("/api/projects/" + project + "/settings"), lanToken, settingsJson(sales, version(project)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PROJECT_ACTION_FORBIDDEN"));
        send(put("/api/projects/" + project + "/pm"), lanToken, pmJson(dung, 50))
                .andExpect(status().isForbidden());
        send(post("/api/projects/" + project + "/close"), lanToken, "")
                .andExpect(status().isForbidden());

        send(put("/api/projects/" + project + "/settings"), chiToken, settingsJson(sales, version(project)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ownerDepartment.code").value("SALES"))
                .andExpect(jsonPath("$.data.type").value("ODC"))
                .andExpect(jsonPath("$.data.billable").value(true));
    }

    @Test
    void outsidersCannotEdit() throws Exception {
        UUID project = createProject("HRM", ptpm, lan);
        long version = version(project);
        for (String token : List.of(anToken, binhToken, minhToken, hrToken)) {
            send(put("/api/projects/" + project), token, updateJson("Hacked", today.minusDays(30), null, version))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("PROJECT_ACTION_FORBIDDEN"));
        }
    }

    @Test
    void staleVersionIsRejected() throws Exception {
        UUID project = createProject("HRM", ptpm, lan);
        long version = version(project);

        send(put("/api/projects/" + project), lanToken, updateJson("First", today.minusDays(30), null, version))
                .andExpect(status().isOk());
        entityManager.flush();
        send(put("/api/projects/" + project), lanToken, updateJson("Second", today.minusDays(30), null, version))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_VERSION"));
    }

    @Test
    void shorteningTheProjectIsBlockedWhileAllocationsRunPastTheNewEnd() throws Exception {
        UUID project = createProject("HRM", ptpm, lan);
        member(project, an, 50, today.minusDays(5), today.plusDays(60));

        send(put("/api/projects/" + project), lanToken,
                updateJson("HRM", today.minusDays(30), today.plusDays(30), version(project)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROJECT_MEMBER_OUTSIDE_DATES"));

        // Kéo dài dự án không tự kéo dài phân bổ
        send(put("/api/projects/" + project), lanToken,
                updateJson("HRM", today.minusDays(30), today.plusDays(90), version(project)))
                .andExpect(status().isOk());
        assertThat(allocationQueryService.allocationsOf(an, today, today.plusDays(120)))
                .extracting(AllocationView::toDate).allMatch(day -> !day.isAfter(today.plusDays(60)))
                .contains(today.plusDays(60));
    }

    @Test
    void movingTheStartMovesTheFirstPm() throws Exception {
        UUID project = createProject("HRM", ptpm, lan);

        send(put("/api/projects/" + project), lanToken, updateJson("HRM", today.minusDays(40), null, version(project)))
                .andExpect(status().isOk());

        entityManager.flush();
        assertThat(pmRow(project).getFromDate()).isEqualTo(today.minusDays(40));
    }

    // ===== Đổi PM =====

    @Test
    void changingThePmKeepsHistory() throws Exception {
        UUID project = createProject("HRM", ptpm, lan);

        send(put("/api/projects/" + project + "/pm"), chiToken, pmJson(dung, 30))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pm.id").value(dung.toString()));

        assertThat(projectQueryService.projectManagerOn(project, today)).contains(dung);
        assertThat(projectQueryService.projectManagerOn(project, today.minusDays(1))).contains(lan);
        assertThat(projectAccessService.roleOf(project, lan, today)).isEmpty();
        assertThat(projectAccessService.roleOf(project, lan, today.minusDays(1))).contains(ProjectRole.PM);
        // Không còn % của PM (workload bước 3): tải của PM cũng tính từ task
        assertThat(memberRepository.findAllByProjectId(project)).filteredOn(row -> row.getEmployeeId().equals(dung))
                .extracting(ProjectMember::getAllocationPercent).containsExactly((Integer) null);

        // PM cũ mất quyền ngay
        send(put("/api/projects/" + project), lanToken, updateJson("X", today.minusDays(30), null, version(project)))
                .andExpect(status().isForbidden());
        send(put("/api/projects/" + project), dungToken, updateJson("X", today.minusDays(30), null, version(project)))
                .andExpect(status().isOk());
    }

    @Test
    void sameDayCorrectionLeavesNoEmptyPeriod() throws Exception {
        UUID project = createProject("HRM", ptpm, lan);
        send(put("/api/projects/" + project + "/pm"), chiToken, pmJson(dung, 30)).andExpect(status().isOk());

        send(put("/api/projects/" + project + "/pm"), chiToken, pmJson(minh, 40)).andExpect(status().isOk());

        assertThat(memberRepository.findAllByProjectId(project)).extracting(ProjectMember::getEmployeeId)
                .containsExactlyInAnyOrder(lan, minh);
    }

    @Test
    void samePersonChangesNothing() throws Exception {
        UUID project = createProject("HRM", ptpm, lan);

        // Client cũ còn gửi %: bỏ qua; chọn lại đúng PM hiện tại thì không có gì đổi
        send(put("/api/projects/" + project + "/pm"), chiToken, pmJson(lan, 80)).andExpect(status().isOk());

        assertThat(memberRepository.findAllByProjectId(project)).singleElement()
                .satisfies(row -> assertThat(row.getAllocationPercent()).isNull());
    }

    @Test
    void anObserverCanBecomeThePmButAnAllocatedMemberMustLeaveFirst() throws Exception {
        UUID project = createProject("HRM", ptpm, lan);
        observer(project, chiToken, dung).andExpect(status().isCreated());
        member(project, an, 50, today.minusDays(5), null);

        send(put("/api/projects/" + project + "/pm"), chiToken, pmJson(an, 50))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROJECT_EMPLOYEE_ALREADY_IN_PROJECT"));

        send(put("/api/projects/" + project + "/pm"), chiToken, pmJson(dung, 50)).andExpect(status().isOk());
        assertThat(projectAccessService.roleOf(project, dung, today)).contains(ProjectRole.PM);
    }

    // ===== Ai xem gì =====

    @Test
    void everyEmployeeSeesGeneralInformationAndParticipants() throws Exception {
        UUID project = createProject("HRM", ptpm, lan);

        // An không tham gia, Minh là trưởng phòng khác: vẫn mở được, không 404
        mockMvc.perform(get("/api/projects/" + project).header(HttpHeaders.AUTHORIZATION, anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("Project HRM"))
                .andExpect(jsonPath("$.data.pm.fullName").value("Lan"))
                .andExpect(jsonPath("$.data.myRole").value(nullValue()))
                .andExpect(jsonPath("$.data.can.viewTaskContent").value(false))
                .andExpect(jsonPath("$.data.can.editDetails").value(false));
        mockMvc.perform(get("/api/projects/by-code/hrm").header(HttpHeaders.AUTHORIZATION, minhToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(project.toString()));
        mockMvc.perform(get("/api/projects/" + UUID.randomUUID()).header(HttpHeaders.AUTHORIZATION, anToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PROJECT_NOT_FOUND"));
    }

    @Test
    void descriptionIsHiddenFromPeopleOutsideTheProject() throws Exception {
        UUID project = createProject("HRM", ptpm, lan);
        send(put("/api/projects/" + project), lanToken, updateJson("HRM", today.minusDays(30), null, version(project)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.description").value("Text"));
        observer(project, lanToken, dung).andExpect(status().isCreated());
        entityManager.flush();

        for (String token : List.of(lanToken, dungToken, chiToken, thanhToken, adminToken)) {
            mockMvc.perform(get("/api/projects/" + project).header(HttpHeaders.AUTHORIZATION, token))
                    .andExpect(jsonPath("$.data.description").value("Text"));
        }
        for (String token : List.of(anToken, binhToken, minhToken, hrToken)) {
            mockMvc.perform(get("/api/projects/" + project).header(HttpHeaders.AUTHORIZATION, token))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.name").value("HRM"))
                    .andExpect(jsonPath("$.data.billable").value(false))
                    .andExpect(jsonPath("$.data.description").value(nullValue()));
        }
    }

    @Test
    void anonymousCannotReadProjects() throws Exception {
        mockMvc.perform(get("/api/projects")).andExpect(status().isUnauthorized());
    }

    @Test
    void loadIsHiddenFromOutsidersButNotFromThePersonTheirHeadPmHeadsOrHr() throws Exception {
        UUID project = createProject("HRM", sales, lan); // phòng chủ quản: Kinh doanh, trưởng phòng Minh
        member(project, an, 50, today.minusDays(5), null); // An thuộc PTPM, trưởng phòng Chi

        // Người ngoài: thấy tên, không thấy tải
        members(project, dungToken)
                .andExpect(jsonPath("$.data[*].employee.fullName", contains("Lan", "An")))
                .andExpect(jsonPath("$.data[0].projectMinutesPerWeek").value(nullValue()))
                .andExpect(jsonPath("$.data[1].projectMinutesPerWeek").value(nullValue()))
                .andExpect(jsonPath("$.data[1].zone").value(nullValue()));

        for (String token : List.of(lanToken, minhToken, thanhToken, hrToken, adminToken)) {
            members(project, token)
                    .andExpect(jsonPath("$.data[1].projectMinutesPerWeek").value(0))
                    .andExpect(jsonPath("$.data[1].zone").value("GREEN"));
        }
        // An thấy tải của mình; Chi là trưởng phòng của An (người duyệt phân bổ) dù phòng khác phòng chủ quản
        members(project, anToken)
                .andExpect(jsonPath("$.data[1].projectMinutesPerWeek").value(0))
                .andExpect(jsonPath("$.data[0].projectMinutesPerWeek").value(nullValue()));
        members(project, chiToken)
                .andExpect(jsonPath("$.data[1].projectMinutesPerWeek").value(0))
                .andExpect(jsonPath("$.data[0].projectMinutesPerWeek").value(nullValue()));
    }

    @Test
    void listFiltersAndMarksMyRole() throws Exception {
        UUID hrm = createProject("HRM", ptpm, lan);
        createProject("CRM", sales, dung);
        observer(hrm, chiToken, an).andExpect(status().isCreated());

        mockMvc.perform(get("/api/projects").header(HttpHeaders.AUTHORIZATION, anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[*].code", contains("CRM", "HRM")))
                .andExpect(jsonPath("$.data.content[1].myRole").value("OBSERVER"))
                .andExpect(jsonPath("$.data.content[1].memberCount").value(2))
                .andExpect(jsonPath("$.data.totalElements").value(2));
        mockMvc.perform(get("/api/projects?mine=true").header(HttpHeaders.AUTHORIZATION, anToken))
                .andExpect(jsonPath("$.data.content[*].code", contains("HRM")));
        mockMvc.perform(get("/api/projects?q=crm").header(HttpHeaders.AUTHORIZATION, anToken))
                .andExpect(jsonPath("$.data.content[*].code", contains("CRM")));
        mockMvc.perform(get("/api/projects?departmentId=" + ptpm + "&type=INTERNAL&status=ACTIVE")
                        .header(HttpHeaders.AUTHORIZATION, anToken))
                .andExpect(jsonPath("$.data.content[*].code", contains("HRM")));
        mockMvc.perform(get("/api/projects?mine=true").header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(0));
    }

    @Test
    void pmAndMembersCarryTheirProfilePhotoLink() throws Exception {
        when(avatars.urlsOf(any())).thenAnswer(call -> {
            Collection<UUID> ids = call.getArgument(0);
            return ids.contains(lan) ? Map.of(lan, "https://files.test/lan.jpg") : Map.of();
        });
        UUID hrm = createProject("HRM", ptpm, lan);
        observer(hrm, chiToken, an).andExpect(status().isCreated());

        mockMvc.perform(get("/api/projects").header(HttpHeaders.AUTHORIZATION, anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].pm.avatarUrl").value("https://files.test/lan.jpg"));
        mockMvc.perform(get("/api/projects/" + hrm).header(HttpHeaders.AUTHORIZATION, anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.pm.avatarUrl").value("https://files.test/lan.jpg"));
        members(hrm, anToken)
                .andExpect(jsonPath("$.data[?(@.employee.fullName == 'Lan')].employee.avatarUrl",
                        contains("https://files.test/lan.jpg")))
                .andExpect(jsonPath("$.data[?(@.employee.fullName == 'An')].employee.avatarUrl",
                        contains(nullValue())));
    }

    @Test
    void listFiltersByDateBasedStageLikeTheBadges() throws Exception {
        Map<String, Object[]> dates = new LinkedHashMap<>();
        dates.put("STNEXT", new Object[]{today.plusDays(5), null});              // chưa bắt đầu
        dates.put("STOPEN", new Object[]{today.minusDays(30), null});            // đang chạy, chưa có ngày kết thúc
        dates.put("STFAR", new Object[]{today.minusDays(30), today.plusDays(15)}); // đang chạy, còn hơn 14 ngày
        dates.put("STSOON", new Object[]{today.minusDays(30), today.plusDays(14)}); // sắp kết thúc (biên 14 ngày)
        dates.put("STTODAY", new Object[]{today.minusDays(30), today});          // sắp kết thúc (hôm nay là ngày cuối)
        dates.put("STLATE", new Object[]{today.minusDays(30), today.minusDays(1)}); // quá hạn
        dates.put("STDONE", new Object[]{today.minusDays(30), today.minusDays(1)}); // đã đóng (không tính quá hạn)
        for (var entry : dates.entrySet()) {
            UUID id = createProject(entry.getKey(), ptpm, lan);
            jdbcTemplate.update("update projects set start_date = ?, end_date = ? where id = ?",
                    entry.getValue()[0], entry.getValue()[1], id);
        }
        jdbcTemplate.update("update projects set status = 'CLOSED', closed_on = ? where code = 'STDONE'", today);

        Map<String, List<String>> expected = Map.of(
                "NOT_STARTED", List.of("STNEXT"),
                "RUNNING", List.of("STFAR", "STOPEN"),
                "ENDING_SOON", List.of("STSOON", "STTODAY"),
                "OVERDUE", List.of("STLATE"),
                "CLOSED", List.of("STDONE"));
        for (var entry : expected.entrySet()) {
            mockMvc.perform(get("/api/projects?q=ST&size=50&stage=" + entry.getKey())
                            .header(HttpHeaders.AUTHORIZATION, adminToken))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.content[*].code", contains(entry.getValue().toArray())));
        }
        mockMvc.perform(get("/api/projects?stage=SOMEDAY").header(HttpHeaders.AUTHORIZATION, adminToken))
                .andExpect(status().isBadRequest());
    }

    // ===== Người quan sát =====

    @Test
    void pmManagesObserversWhoHaveNoAllocation() throws Exception {
        UUID project = createProject("HRM", ptpm, lan);

        observer(project, anToken, dung)
                .andExpect(status().isForbidden());
        observer(project, lanToken, dung)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data[1].role").value("OBSERVER"))
                .andExpect(jsonPath("$.data[1].projectMinutesPerWeek").value(nullValue()));
        observer(project, lanToken, dung)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROJECT_EMPLOYEE_ALREADY_IN_PROJECT"));
        observer(project, lanToken, lan).andExpect(status().isConflict());

        assertThat(allocationQueryService.allocatedPercentOn(dung, today)).isZero();

        // Quan sát được xem task, không được sửa dự án
        mockMvc.perform(get("/api/projects/" + project).header(HttpHeaders.AUTHORIZATION, dungToken))
                .andExpect(jsonPath("$.data.myRole").value("OBSERVER"))
                .andExpect(jsonPath("$.data.can.viewTaskContent").value(true))
                .andExpect(jsonPath("$.data.can.editDetails").value(false));

        send(delete("/api/projects/" + project + "/observers/" + lan), lanToken, "")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("PROJECT_OBSERVER_NOT_FOUND"));
        send(delete("/api/projects/" + project + "/observers/" + dung), lanToken, "")
                .andExpect(status().isNoContent());
        entityManager.flush();
        assertThat(projectAccessService.roleOf(project, dung, today)).isEmpty();
    }

    @Test
    void terminatedEmployeeCannotObserve() throws Exception {
        UUID project = createProject("HRM", ptpm, lan);
        org.status(dung, EmployeeStatus.TERMINATED);

        observer(project, lanToken, dung)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROJECT_EMPLOYEE_NOT_ACTIVE"));
    }

    // ===== Đóng dự án =====

    @Test
    void closedProjectIsReadOnlyAndEveryoneLeaves() throws Exception {
        UUID project = createProject("HRM", ptpm, lan);
        observer(project, lanToken, dung).andExpect(status().isCreated());

        send(post("/api/projects/" + project + "/close"), chiToken, "")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CLOSED"))
                .andExpect(jsonPath("$.data.closedOn").value(today.toString()))
                .andExpect(jsonPath("$.data.pm.id").value(lan.toString()))
                .andExpect(jsonPath("$.data.can.close").value(false))
                .andExpect(jsonPath("$.data.can.manageSettings").value(false));

        send(post("/api/projects/" + project + "/close"), chiToken, "")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROJECT_CLOSED"));
        send(put("/api/projects/" + project), chiToken, updateJson("X", today.minusDays(30), null, version(project)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PROJECT_CLOSED"));
        observer(project, chiToken, an).andExpect(status().isConflict());

        assertThat(memberRepository.findAllByProjectId(project)).allSatisfy(row ->
                assertThat(row.getToDate()).isEqualTo(today));
        assertThat(allocationQueryService.allocatedPercentOn(lan, today)).isZero();
    }

    // ===== Service public =====

    @Test
    void activeProjectManagersOfFindsThePmOfProjectsTheMemberIsIn() throws Exception {
        UUID hrm = createProject("HRM", ptpm, lan);
        UUID crm = createProject("CRM", sales, dung);
        UUID closed = createProject("OLD", ptpm, minh);
        member(hrm, an, 50, today.minusDays(5), today.plusDays(10));
        member(crm, an, 25, today.plusDays(20), null);
        member(closed, an, 25, today.minusDays(5), null);
        observer(hrm, lanToken, binh).andExpect(status().isCreated());
        send(post("/api/projects/" + closed + "/close"), chiToken, "").andExpect(status().isOk());

        assertThat(projectQueryService.activeProjectManagersOf(an, today, today)).containsExactly(lan);
        assertThat(projectQueryService.activeProjectManagersOf(an, today, today.plusDays(30)))
                .containsExactlyInAnyOrder(lan, dung);
        // PM và người quan sát không phải thành viên
        assertThat(projectQueryService.activeProjectManagersOf(lan, today, today)).isEmpty();
        assertThat(projectQueryService.activeProjectManagersOf(binh, today, today)).isEmpty();
    }

    @Test
    void allocationsCoverPmAndMembersOfRunningProjects() throws Exception {
        UUID hrm = createProject("HRM", ptpm, lan);
        UUID crm = createProject("CRM", sales, dung);
        member(hrm, an, 50, today.minusDays(5), null);
        member(crm, an, 25, today.minusDays(5), today.minusDays(1));

        List<AllocationView> allocations = allocationQueryService.allocationsOf(an, today, today);

        // % tính từ task (workload bước 3): chưa có việc thì 0%, nhưng dự án đang tham gia vẫn có dòng
        assertThat(allocations).singleElement().satisfies(view -> {
            assertThat(view.projectCode()).isEqualTo("HRM");
            assertThat(view.percent()).isZero();
            assertThat(view.role()).isEqualTo(ProjectRole.MEMBER);
        });
        assertThat(allocationQueryService.allocationsOf(lan, today, today)).extracting(AllocationView::role)
                .containsExactly(ProjectRole.PM);
    }

    @Test
    void orgQueriesUsedForProjectRightsFollowValidHeads() {
        assertThat(orgQueryService.headOfDepartment(ptpm)).contains(chi);
        assertThat(orgQueryService.departmentsHeadedBy(chi)).containsExactly(ptpm);
        assertThat(orgQueryService.directorId()).contains(thanh);
        assertThat(orgQueryService.departmentRefs(List.of(ptpm)).get(ptpm).code()).isEqualTo("PTPM");
        assertThat(orgQueryService.officeRefs(List.of(hn)).get(hn).code()).isEqualTo("HN");

        org.status(chi, EmployeeStatus.TERMINATED);
        assertThat(orgQueryService.headOfDepartment(ptpm)).isEmpty();
        assertThat(orgQueryService.departmentsHeadedBy(chi)).isEmpty();
    }

    @Test
    void validationMessageNamesTheBlockedMembers() throws Exception {
        UUID project = createProject("HRM", ptpm, lan);
        String code = employeeRepository.findById(an).orElseThrow().getEmployeeCode();
        member(project, an, 50, today.minusDays(5), null);

        send(put("/api/projects/" + project), lanToken,
                updateJson("HRM", today.minusDays(30), today.plusDays(1), version(project)))
                .andExpect(jsonPath("$.message", containsString(code)));
    }

    // ===== Ô chọn người (GET /api/projects/people) =====

    @Test
    void peoplePickerFindsAnyoneButOnlyForPeopleWhoStaffProjects() throws Exception {
        people(dungToken, "Lan").andExpect(status().isForbidden());

        people(chiToken, "Lan").andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.id == '" + lan + "')].department.code").value(contains("SALES")))
                .andExpect(jsonPath("$.data[0]", not(hasKey("workEmail"))));
        people(thanhToken, "Dung").andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", hasItem(dung.toString())));
        people(adminToken, "Binh").andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", hasItem(binh.toString())));

        people(lanToken, "Dung").andExpect(status().isForbidden());
        createProject("pick", sales, lan);
        // PM chọn được người phòng khác
        people(lanToken, "Dung").andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].id", hasItem(dung.toString())));
    }

    @Test
    void peoplePickerNeedsTwoCharacters() throws Exception {
        people(chiToken, " a ").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    // ===== Hỗ trợ =====

    private ResultActions people(String token, String keyword) throws Exception {
        return mockMvc.perform(get("/api/projects/people").param("keyword", keyword)
                .header(HttpHeaders.AUTHORIZATION, token));
    }

    private UUID createProject(String code, UUID departmentId, UUID pm) throws Exception {
        String body = send(post("/api/projects"), adminToken, createJson(code, departmentId, pm, 50))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.data.id"));
    }

    /** Thành viên có phân bổ: ghi thẳng, luồng tạo thật là đề xuất phân bổ của 3.4. */
    private void member(UUID projectId, UUID employeeId, int percent, LocalDate from, LocalDate to) {
        ProjectMember row = new ProjectMember();
        row.setProjectId(projectId);
        row.setEmployeeId(employeeId);
        row.setRole(ProjectRole.MEMBER);
        row.setAllocationPercent(percent);
        row.setFromDate(from);
        row.setToDate(to);
        memberRepository.saveAndFlush(row);
    }

    private ProjectMember pmRow(UUID projectId) {
        return memberRepository.findByProjectIdAndRoleAndToDateIsNull(projectId, ProjectRole.PM).orElseThrow();
    }

    private long version(UUID projectId) {
        entityManager.flush();
        return jdbcTemplate.queryForObject("select version from projects where id = ?", Long.class, projectId);
    }

    private ResultActions observer(UUID projectId, String token, UUID employeeId) throws Exception {
        return send(post("/api/projects/" + projectId + "/observers"), token,
                "{\"employeeId\": \"" + employeeId + "\"}");
    }

    private ResultActions members(UUID projectId, String token) throws Exception {
        return mockMvc.perform(get("/api/projects/" + projectId + "/members")
                .header(HttpHeaders.AUTHORIZATION, token)).andExpect(status().isOk());
    }

    private String createJson(String code, UUID departmentId, UUID pm, int percent) {
        return """
                {"code": "%s", "name": "Project %s", "type": "INTERNAL", "billable": false,
                 "ownerDepartmentId": "%s", "officeId": "%s", "pmEmployeeId": "%s", "pmAllocationPercent": %d,
                 "startDate": "%s"}
                """.formatted(code, code.toUpperCase(), departmentId, hn, pm, percent, today.minusDays(30));
    }

    private static String updateJson(String name, LocalDate start, LocalDate end, long version) {
        return """
                {"name": "%s", "description": "Text", "startDate": "%s", "endDate": %s, "version": %d}
                """.formatted(name, start, end == null ? "null" : "\"" + end + "\"", version);
    }

    private String settingsJson(UUID departmentId, long version) {
        return """
                {"type": "ODC", "billable": true, "ownerDepartmentId": "%s", "officeId": "%s", "version": %d}
                """.formatted(departmentId, dn, version);
    }

    private static String pmJson(UUID employeeId, int percent) {
        return "{\"employeeId\": \"" + employeeId + "\", \"allocationPercent\": " + percent + "}";
    }

    private JdbcTemplate audit() {
        entityManager.flush();
        return jdbcTemplate;
    }

    private String token(String email, String role, UUID employeeId) {
        var user = users.create(email, UserStatus.ACTIVE, role);
        return tokens.bearer(employeeFactory.link(user, employeeRepository.findById(employeeId).orElseThrow()));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, String json) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, token)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }
}
