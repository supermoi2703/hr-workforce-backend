package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.UUID;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasItems;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.notNullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Gantt dự án và lịch tải (workload bước 5, README module project mục 7.5, 8.6).
 * <p>
 * Công ty mẫu: phòng PTPM (trưởng phòng Chi), team Backend có trưởng team Bình và An. Phòng Kinh doanh (trưởng phòng Minh)
 * có Lan. Hà là HR văn phòng Hà Nội. Dự án HRM của PTPM, PM Chi, có An và Bình. Dự án CRM của Kinh doanh, PM Lan, có An.
 */
@Transactional
class WorkloadTimelineIntegrationTest extends AbstractIntegrationTest {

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
    private ProjectMemberRepository memberRepository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private Clock clock;
    @Autowired
    private EntityManager entityManager;

    private LocalDate today;
    private UUID hn;
    private UUID ptpm;
    private UUID backend;
    private UUID an;
    private UUID hrm;
    private UUID crm;
    private String chiToken;
    private String anToken;
    private String minhToken;
    private String lanToken;
    private String hrToken;

    @BeforeEach
    void setUp() throws Exception {
        today = LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
        hn = org.office("TLHN");
        ptpm = org.department("TLDEV", false);
        UUID sales = org.department("TLSALE", false);
        backend = org.team("TLBACK", ptpm);
        UUID chi = org.employee("Chi", hn, ptpm, null);
        UUID binh = org.employee("Binh", hn, ptpm, backend);
        an = org.employee("An", hn, ptpm, backend);
        UUID minh = org.employee("Minh", hn, sales, null);
        UUID lan = org.employee("Lan", hn, sales, null);
        UUID ha = org.employee("Ha", hn, sales, null);
        org.head(ptpm, chi);
        org.head(sales, minh);
        org.lead(backend, binh);
        chiToken = token("chi@tl.test", RoleCodes.MANAGER, chi);
        anToken = token("an@tl.test", RoleCodes.EMPLOYEE, an);
        minhToken = token("minh@tl.test", RoleCodes.MANAGER, minh);
        lanToken = token("lan@tl.test", RoleCodes.EMPLOYEE, lan);
        hrToken = token("ha@tl.test", RoleCodes.HR, ha);
        String adminToken = tokens.bearer(users.create("admin@tl.test", UserStatus.ACTIVE, RoleCodes.ADMIN));

        hrm = project(adminToken, "TLHRM", ptpm, chi);
        crm = project(adminToken, "TLCRM", sales, lan);
        member(hrm, an);
        member(hrm, binh);
        member(crm, an);

        String parent = task(chiToken, hrm, "Cha", an, 1200, null, today.plusDays(20), null);
        task(chiToken, hrm, "Con", an, 600, today, today.plusDays(10), parent);
        String cancelled = task(chiToken, hrm, "Huy", an, 300, today, today.plusDays(5), null);
        String done = task(chiToken, hrm, "Xong", binh, 300, today.minusDays(3), today.minusDays(1), null);
        task(chiToken, hrm, "Backlog", binh, 300, null, null, null);
        task(lanToken, crm, "Khach hang", an, 300, today, today.plusDays(5), null);
        jdbc.update("update work_items set status = 'CANCELLED' where id = ?", UUID.fromString(cancelled));
        jdbc.update("update work_items set status = 'DONE', remaining_minutes = 0 where id = ?", UUID.fromString(done));
        // Đổi trạng thái bằng SQL: bỏ bản việc đang giữ trong phiên để API đọc lại từ DB
        entityManager.clear();
    }

    // ===== Gantt dự án

    @Test
    void theGanttShowsLeafTasksDoneOnesAndPeopleWithZones() throws Exception {
        send(get("/api/projects/" + hrm + "/timeline"), chiToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.tasks[*].title", containsInAnyOrder("Con", "Xong")))
                .andExpect(jsonPath("$.data.unscheduledCount").value(1))
                .andExpect(jsonPath("$.data.people[*].person.fullName", hasItems("An", "Binh", "Chi")))
                .andExpect(jsonPath("$.data.people[?(@.person.fullName == 'An')].zone", hasItem(notNullValue())))
                .andExpect(jsonPath("$.data.people[?(@.person.fullName == 'An')].openTaskCount", hasItem(1)))
                .andExpect(jsonPath("$.data.tasks[?(@.title == 'Con')].parentKey", hasItem(notNullValue())));
    }

    @Test
    void theGanttNeedsTaskContentAccessAndAShortEnoughRange() throws Exception {
        send(get("/api/projects/" + hrm + "/timeline"), minhToken).andExpect(status().isForbidden());
        send(get("/api/projects/" + hrm + "/timeline").param("from", today.toString())
                .param("to", today.plusDays(200).toString()), chiToken)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("TIMELINE_RANGE_TOO_LONG"));
    }

    // ===== Lịch một người

    @Test
    void aManagerSeesTasksOfTheirProjectButOnlyCountsElsewhere() throws Exception {
        schedule(chiToken, today, today.plusDays(13))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.days", hasSize(14)))
                .andExpect(jsonPath("$.data.projects[?(@.code == 'TLHRM')].canViewTasks", hasItem(true)))
                .andExpect(jsonPath("$.data.projects[?(@.code == 'TLHRM')].tasks[*].title", hasItem("Con")))
                .andExpect(jsonPath("$.data.projects[?(@.code == 'TLCRM')].canViewTasks", hasItem(false)))
                .andExpect(jsonPath("$.data.projects[?(@.code == 'TLCRM')].hiddenTaskCount", hasItem(1)))
                .andExpect(jsonPath("$.data.projects[?(@.code == 'TLCRM')].hiddenMinutes", hasItem(300)))
                .andExpect(jsonPath("$.data.projects[?(@.code == 'TLCRM')].tasks[*]", hasSize(0)))
                .andExpect(jsonPath("$.data.projects[?(@.code == 'TLCRM')].pm.fullName", hasItem("Lan")));
        // Chính An là thành viên CRM nên thấy tên việc; khoảng dài thì không có tải theo ngày
        schedule(anToken, today, today.plusDays(60))
                .andExpect(jsonPath("$.data.days", hasSize(0)))
                .andExpect(jsonPath("$.data.projects[?(@.code == 'TLCRM')].tasks[*].title", hasItem("Khach hang")));
    }

    // ===== Cả nhóm

    @Test
    void theTeamViewListsPeopleTheViewerCanSeeHeaviestFirstWithOvertime() throws Exception {
        LocalDate monday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        var start = monday.atTime(18, 0).atZone(OrgConstants.BUSINESS_ZONE).toOffsetDateTime();
        jdbc.update("""
                insert into overtime_requests (employee_id, work_date, start_at, end_at, kind, status,
                                               requested_by_employee_id)
                values (?, ?, ?, ?, 'CLAIMED', 'ACTIVE', ?)
                """, an, monday, start, start.plusMinutes(120), an);

        send(get("/api/allocations/team").param("departmentId", ptpm.toString()), chiToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.people[*].person.fullName", hasItems("An", "Binh")))
                .andExpect(jsonPath("$.data.people[*].person.fullName", not(hasItem("Lan"))))
                .andExpect(jsonPath("$.data.people[0].person.fullName").value("An"))
                .andExpect(jsonPath("$.data.people[0].teamName").value("Team TLBACK"))
                .andExpect(jsonPath("$.data.people[0].teamId").value(backend.toString()))
                .andExpect(jsonPath("$.data.people[0].weeks[*].overtimeMinutes", hasItem(120)))
                .andExpect(jsonPath("$.data.counts.GREEN", notNullValue()));
        send(get("/api/allocations/team"), anToken).andExpect(status().isForbidden());
        send(get("/api/allocations/team").param("officeId", hn.toString()), hrToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.people[*].person.fullName", hasItems("An", "Lan")));
    }

    // ===== Hỗ trợ

    private UUID project(String adminToken, String code, UUID departmentId, UUID pm) throws Exception {
        return UUID.fromString(read(send(post("/api/projects"), adminToken, """
                {"code": "%s", "name": "Project %s", "type": "INTERNAL", "billable": false,
                 "ownerDepartmentId": "%s", "officeId": "%s", "pmEmployeeId": "%s", "startDate": "%s"}
                """.formatted(code, code, departmentId, hn, pm, today.minusDays(60)))
                .andExpect(status().isCreated()), "$.data.id"));
    }

    private void member(UUID projectId, UUID employeeId) {
        ProjectMember row = new ProjectMember();
        row.setProjectId(projectId);
        row.setEmployeeId(employeeId);
        row.setRole(ProjectRole.MEMBER);
        row.setFromDate(today.minusDays(30));
        memberRepository.saveAndFlush(row);
    }

    private String task(String token, UUID projectId, String title, UUID assignee, int minutes, LocalDate start,
                        LocalDate due, String parentId) throws Exception {
        String json = "{\"title\": \"%s\", \"assigneeId\": \"%s\", \"estimateMinutes\": %d".formatted(title, assignee,
                minutes)
                + (start == null ? "" : ", \"startDate\": \"" + start + "\"")
                + (due == null ? "" : ", \"dueDate\": \"" + due + "\"")
                + (parentId == null ? "" : ", \"parentId\": \"" + parentId + "\"") + "}";
        return read(send(post("/api/projects/" + projectId + "/tasks"), token, json)
                .andExpect(status().isCreated()), "$.data.card.id");
    }

    private ResultActions schedule(String token, LocalDate from, LocalDate to) throws Exception {
        return send(get("/api/allocations").param("employeeId", an.toString()).param("from", from.toString())
                .param("to", to.toString()), token);
    }

    private String token(String email, String role, UUID employeeId) {
        var user = users.create(email, UserStatus.ACTIVE, role);
        return tokens.bearer(employeeFactory.link(user, employeeRepository.findById(employeeId).orElseThrow()));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, token));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String token, String json) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, token)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String read(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }
}
