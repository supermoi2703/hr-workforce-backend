package com.hrmworkforce.backend.modules.worklog;

import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.worklog.service.WorklogService;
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

import java.sql.Timestamp;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Worklog đọc giờ làm thêm, ot-kpi.md mục 1.5 và mục 6 (T12, T13), viết từ đặc tả. An là thành viên dự án WO, giờ chuẩn
 8 giờ (payroll.hours_per_day), trần cứng 12 giờ (overtime.max_daily_total_hours). Phiếu OT ghi thẳng bằng SQL; phần
 "phiếu đổi trạng thái" gọi recomputeDay như WorklogOvertimeListener làm sau commit.
 */
@Transactional
class WorklogOvertimeIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = OrgConstants.BUSINESS_ZONE;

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
    private JdbcTemplate jdbc;
    @Autowired
    private WorklogService worklogService;
    @Autowired
    private Clock clock;

    private UUID an;
    private String anToken;
    private UUID project;
    private UUID task;
    private LocalDate monday;
    private LocalDate sunday;

    @BeforeEach
    void setUp() {
        LocalDate today = LocalDate.now(clock.withZone(ZONE));
        monday = today.minusDays(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        sunday = monday.minusDays(1);
        UUID office = org.office("WOHN");
        UUID department = org.department("WODEV", false);
        an = org.employee("An", office, department, null);
        project = UUID.randomUUID();
        task = UUID.randomUUID();
        jdbc.update("""
                insert into projects (id, code, name, type, owner_department_id, office_id, start_date)
                values (?, 'WO', 'Overtime log', 'INTERNAL', ?, ?, ?)
                """, project, department, office, today.minusDays(60));
        jdbc.update("""
                insert into work_items (id, project_id, number, task_key, title, assignee_employee_id, estimate_minutes,
                                        remaining_minutes)
                values (?, ?, 1, 'WO-1', 'Việc', ?, 6000, 6000)
                """, task, project, an);
        jdbc.update("""
                insert into project_members (project_id, employee_id, role, allocation_percent, from_date)
                values (?, ?, 'MEMBER', 50, ?)
                """, project, an, today.minusDays(60));
        User user = users.create("an@worklog-ot.test", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        anToken = tokens.bearer(employeeFactory.link(user, employeeRepository.findById(an).orElseThrow()));
    }

    @Test
    void t12_nineHoursWithoutOvertimeKeepsOneHourWaiting() throws Exception {
        log(monday, 300).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.otState").value("NONE"))
                .andExpect(jsonPath("$.data.overCapMinutes").value(0));
        log(monday, 240).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.otState").value("WAIT"))
                .andExpect(jsonPath("$.data.overCapMinutes").value(60));
        // Giờ chờ OT vẫn tính vào giờ thực tế của việc
        assertThat(jdbc.queryForObject("select logged_minutes from work_items where id = ?", Integer.class, task))
                .isEqualTo(540);
    }

    @Test
    void t13_approvedClaimForThatHourTurnsItOk() throws Exception {
        log(monday, 300);
        String late = id(log(monday, 240));
        overtime(monday, 18, 19, "ACTIVE");
        worklogService.recomputeDay(an, monday);

        assertThat(state(late)).isEqualTo("OK:60");
    }

    @Test
    void cancelledOvertimeTurnsTheRowBackToWaiting() throws Exception {
        UUID ot = overtime(monday, 18, 19, "ACTIVE");
        log(monday, 480);
        log(monday, 60).andExpect(jsonPath("$.data.otState").value("OK"));
        jdbc.update("update overtime_requests set status = 'CANCELLED', close_reason = 'PM_CANCELLED' where id = ?", ot);
        worklogService.recomputeDay(an, monday);

        assertThat(jdbc.queryForList("select ot_state || ':' || over_cap_minutes from worklogs where employee_id = ? "
                + "order by created_at, id", String.class, an)).containsExactly("NONE:0", "WAIT:60");
    }

    @Test
    void deletingALogGivesItsRoomBackToTheOthers() throws Exception {
        String first = id(log(monday, 300));
        String second = id(log(monday, 240));
        mockMvc.perform(delete("/api/worklogs/" + first).header(HttpHeaders.AUTHORIZATION, anToken))
                .andExpect(status().isOk());
        assertThat(state(second)).isEqualTo("NONE:0");
    }

    @Test
    void weekendNeedsOvertime() throws Exception {
        log(sunday, 60).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WORKLOG_DAY_NOT_ALLOWED"));

        overtime(sunday, 9, 12, "ACTIVE");
        log(sunday, 180).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.otState").value("OK"))
                .andExpect(jsonPath("$.data.overCapMinutes").value(180));
        // Quá giờ của phiếu: vẫn lưu, chờ OT
        log(sunday, 60).andExpect(status().isCreated()).andExpect(jsonPath("$.data.otState").value("WAIT"));
    }

    @Test
    void moreThanTwelveHoursADayIsRejected() throws Exception {
        log(monday, 480).andExpect(status().isCreated());
        log(monday, 240).andExpect(status().isCreated());
        log(monday, 15).andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("WORKLOG_DAY_LIMIT"));
    }

    @Test
    void listShowsTheOvertimeState() throws Exception {
        log(monday, 540);
        mockMvc.perform(get("/api/tasks/" + task + "/worklogs").header(HttpHeaders.AUTHORIZATION, anToken))
                .andExpect(jsonPath("$.data[0].otState").value("WAIT"))
                .andExpect(jsonPath("$.data[0].overCapMinutes").value(60));
    }

    private ResultActions log(LocalDate day, int minutes) throws Exception {
        return mockMvc.perform(post("/api/tasks/" + task + "/worklogs").header(HttpHeaders.AUTHORIZATION, anToken)
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"workDate\": \"%s\", \"minutes\": %d}".formatted(day, minutes)));
    }

    private UUID overtime(LocalDate day, int fromHour, int toHour, String status) {
        return jdbc.queryForObject("""
                insert into overtime_requests (employee_id, project_id, task_id, work_date, start_at, end_at, kind, status,
                                               requested_by_employee_id)
                values (?, ?, ?, ?, ?, ?, 'CLAIMED', ?, ?) returning id
                """, UUID.class, an, project, task, day, at(day, fromHour), at(day, toHour), status, an);
    }

    private String state(String worklogId) {
        return jdbc.queryForObject("select ot_state || ':' || over_cap_minutes from worklogs where id = ?::uuid",
                String.class, worklogId);
    }

    private static Timestamp at(LocalDate day, int hour) {
        return Timestamp.from(day.atTime(LocalTime.of(hour, 0)).atZone(ZONE).toInstant());
    }

    private static String id(ResultActions result) throws Exception {
        return JsonPath.read(result.andReturn().getResponse().getContentAsString(), "$.data.id");
    }
}
