package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.LoadAssessment;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.LoadItem;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.Thresholds;
import com.hrmworkforce.backend.modules.project.service.WorkloadService.PersonWorkload;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestEmployeeFactory;
import com.hrmworkforce.backend.support.TestTokens;
import com.hrmworkforce.backend.support.TestUserFactory;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Nguồn dữ liệu của tính tải (README module project mục 7.2): việc nào được tính, ngày theo sprint, xem trước khi giao.
 Chi là trưởng phòng tạo dự án WL, Lan là PM, An là thành viên.
 */
@Transactional
class WorkloadServiceIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private WorkloadService workloadService;
    @Autowired
    private ProjectPeople people;
    @Autowired
    private OrgTestData org;
    @Autowired
    private TestUserFactory users;
    @Autowired
    private TestEmployeeFactory employeeFactory;
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private ProjectMemberRepository memberRepository;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private Clock clock;

    private UUID an;
    private UUID project;
    private String lanToken;
    private LocalDate today;

    @BeforeEach
    void setUp() throws Exception {
        today = LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
        UUID hn = org.office("WLHN");
        UUID dev = org.department("WLDEV", false);
        UUID chi = org.employee("Chi", hn, dev, null);
        UUID lan = org.employee("Lan", hn, dev, null);
        an = org.employee("An", hn, dev, null);
        org.head(dev, chi);
        String chiToken = token("chi@wl.test", RoleCodes.MANAGER, chi);
        lanToken = token("lan@wl.test", RoleCodes.EMPLOYEE, lan);
        project = UUID.fromString(read(send("/api/projects", chiToken, """
                {"code": "WL", "name": "Workload", "type": "INTERNAL", "billable": false, "ownerDepartmentId": "%s",
                 "officeId": "%s", "pmEmployeeId": "%s", "pmAllocationPercent": 50, "startDate": "%s",
                 "sprintEnabled": true}
                """.formatted(dev, hn, lan, today.minusDays(30))).andExpect(status().isCreated()), "$.data.id"));
        ProjectMember row = new ProjectMember();
        row.setProjectId(project);
        row.setEmployeeId(an);
        row.setRole(ProjectRole.MEMBER);
        row.setAllocationPercent(50);
        row.setFromDate(today.minusDays(30));
        memberRepository.saveAndFlush(row);
    }

    @Test
    void thresholdsComeFromThePolicyDefaults() {
        assertThat(workloadService.thresholds()).isEqualTo(Thresholds.DEFAULT);
    }

    @Test
    void aSplitParentCountsOnlyItsChildren() throws Exception {
        String parent = task(", \"estimateMinutes\": 2400, \"dueDate\": \"%s\"".formatted(today.plusDays(20)));
        String child = task(", \"estimateMinutes\": 600, \"dueDate\": \"%s\", \"parentId\": \"%s\""
                .formatted(today.plusDays(20), parent));

        PersonWorkload load = workloadOfAn();

        assertThat(load.spreads()).extracting(s -> s.taskId().toString()).containsExactly(child);
        assertThat(total(load)).isEqualTo(600);
    }

    @Test
    void aSprintTaskWithoutDatesTakesTheSprintDatesAndABacklogTaskIsUnscheduled() throws Exception {
        String sprint = read(send("/api/projects/" + project + "/sprints", lanToken,
                "{\"name\": \"S\", \"startDate\": \"%s\", \"endDate\": \"%s\"}".formatted(today, today.plusDays(13))),
                "$.data.id");
        task(", \"estimateMinutes\": 600, \"sprintId\": \"%s\"".formatted(sprint));
        task(", \"estimateMinutes\": 300");

        PersonWorkload load = workloadOfAn();

        assertThat(load.spreads()).singleElement().satisfies(spread -> {
            assertThat(spread.minutes().firstKey()).isAfterOrEqualTo(today);
            assertThat(spread.minutes().lastKey()).isBeforeOrEqualTo(today.plusDays(13));
        });
        assertThat(total(load)).isEqualTo(600);
        assertThat(load.unscheduledMinutes()).isEqualTo(300);
        assertThat(load.projectMinutes(project, today, today.plusDays(13))).isEqualTo(600);
    }

    @Test
    void aClosedProjectIsNotCounted() throws Exception {
        task(", \"estimateMinutes\": 600, \"dueDate\": \"%s\"".formatted(today.plusDays(10)));
        jdbc.update("update projects set status = 'CLOSED', closed_on = ? where id = ?", today, project);

        assertThat(workloadOfAn().spreads()).isEmpty();
    }

    @Test
    void previewReplacesTheTaskBeingEditedInsteadOfAddingItTwice() throws Exception {
        LocalDate due = today.plusDays(13);
        String id = task(", \"estimateMinutes\": 600, \"dueDate\": \"%s\"".formatted(due));
        EmployeeSummary person = people.summaries(List.of(an)).getFirst();

        LoadAssessment edited = workloadService.preview(person,
                new LoadItem(UUID.fromString(id), project, 1200, TaskSchedule.of(today, due, null, null)), today, due);
        LoadAssessment added = workloadService.preview(person,
                new LoadItem(UUID.randomUUID(), project, 1200, TaskSchedule.of(today, due, null, null)), today, due);

        assertThat(edited.weeks().stream().mapToInt(WorkloadCalculator.WorkloadWeek::loadMinutes).sum()).isEqualTo(1200);
        assertThat(added.weeks().stream().mapToInt(WorkloadCalculator.WorkloadWeek::loadMinutes).sum()).isEqualTo(1800);
    }

    @Test
    void approvedOvertimeAddsCapacityAlsoOnASaturdayAndCountsInTheMonth() {
        LocalDate monday = today.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        LocalDate sunday = monday.plusDays(6);
        int before = workloadOfAn().days().capacity(monday, sunday);

        overtime(monday.plusDays(1), "ACTIVE", 180);
        overtime(monday.plusDays(5), "SETTLED", 240);
        overtime(monday.plusDays(2), "REJECTED", 120);
        overtime(monday.plusDays(3), "CANCELLED", 120);
        overtime(monday.plusDays(4), "WAIT_APPROVAL", 120);

        PersonWorkload load = workloadOfAn();
        assertThat(load.days().capacity(monday, sunday)).isEqualTo(before + 180 + 240);
        assertThat(load.days().extraMinutes(monday, sunday)).isEqualTo(420);
        assertThat(load.days().minutes()).containsKey(monday.plusDays(5));
        assertThat(load.assessment().monthOvertimeMinutes().values().stream().mapToInt(Integer::intValue).sum())
                .isEqualTo(420);
    }

    // ===== Hỗ trợ

    /** Phiếu OT CLAIMED của An ({@code minutes} phút từ 18:00). Phiếu SETTLED tính giờ thật bằng đúng khung. */
    private void overtime(LocalDate day, String status, int minutes) {
        var start = day.atTime(18, 0).atZone(OrgConstants.BUSINESS_ZONE).toOffsetDateTime();
        boolean settled = status.equals("SETTLED");
        jdbc.update("""
                insert into overtime_requests (employee_id, work_date, start_at, end_at, kind, status,
                                               requested_by_employee_id, paid_minutes_normal, day_type)
                values (?, ?, ?, ?, 'CLAIMED', ?, ?, ?, ?)
                """, an, day, start, start.plusMinutes(minutes), status, an, settled ? minutes : 0,
                settled ? "WEEKLY_OFF" : null);
    }

    private PersonWorkload workloadOfAn() {
        return workloadService.workload(people.summaries(List.of(an)), today, today.plusDays(27)).get(an);
    }

    private static int total(PersonWorkload load) {
        return load.spreads().stream().flatMap(s -> s.minutes().values().stream()).mapToInt(Integer::intValue).sum();
    }

    private String task(String extra) throws Exception {
        String json = "{\"title\": \"Việc\", \"assigneeId\": \"%s\"%s}".formatted(an, extra);
        return read(send("/api/projects/" + project + "/tasks", lanToken, json).andExpect(status().isCreated()),
                "$.data.card.id");
    }

    private String token(String email, String role, UUID employeeId) {
        var user = users.create(email, UserStatus.ACTIVE, role);
        return tokens.bearer(employeeFactory.link(user, employeeRepository.findById(employeeId).orElseThrow()));
    }

    private ResultActions send(String url, String token, String json) throws Exception {
        return mockMvc.perform(post(url).header(HttpHeaders.AUTHORIZATION, token)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private static String read(ResultActions result, String path) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), path);
    }
}
