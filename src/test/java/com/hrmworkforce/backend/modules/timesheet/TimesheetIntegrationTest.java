package com.hrmworkforce.backend.modules.timesheet;

import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import com.hrmworkforce.backend.support.TestTokens;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/*
 Bảng công một tuần đã qua của An (văn phòng HN, giờ mặc định 8:30–17:30):
   thứ Hai 8:25–17:35 đúng giờ · thứ Ba 8:31 muộn 1 phút · thứ Tư chỉ chấm vào · thứ Năm không chấm
   thứ Sáu HR khai ngày lễ · thứ Bảy HR khai ngày làm bù, chấm đủ · Chủ nhật nghỉ.
 */
@Transactional
class TimesheetIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private TestTokens tokens;
    @Autowired
    private JdbcTemplate jdbcTemplate;
    @Autowired
    private RolePermissionService rolePermissionService;
    @Autowired
    private OrgTestData org;

    private UUID hanoi;
    private User an;
    private String anToken;
    private String hrToken;
    private String outsiderToken;
    private LocalDate monday;

    @BeforeEach
    void setUp() {
        rolePermissionService.evictAll();
        hanoi = org.office("TS-HN");
        an = people.person("ts.an@test.com", RoleCodes.EMPLOYEE, hanoi);
        anToken = tokens.bearer(an);
        hrToken = tokens.bearer(people.person("ts.hr@test.com", RoleCodes.HR, hanoi));
        outsiderToken = tokens.bearer(people.person("ts.out@test.com", RoleCodes.EMPLOYEE, hanoi));
        monday = LocalDate.now(ZONE).minusDays(7).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    @AfterEach
    void tearDown() {
        rolePermissionService.evictAll();
    }

    @Test
    void weekOfPunchesBecomesTimesheet() throws Exception {
        addSpecialDay(hrToken, monday.plusDays(4), "HOLIDAY", "Nghỉ lễ thử").andExpect(status().isOk());
        addSpecialDay(hrToken, monday.plusDays(5), "WORKDAY", "Làm bù thử").andExpect(status().isOk());
        // O-9: sự kiện chỉ để xem, ngày thứ Ba vẫn tính đi muộn như thường.
        addSpecialDay(hrToken, monday.plusDays(1), "EVENT", "Khám sức khỏe (sáng)").andExpect(status().isOk());

        punch(monday, "08:25:00");
        punch(monday, "17:35:00");
        punch(monday.plusDays(1), "08:31:00");
        punch(monday.plusDays(1), "17:30:00");
        punch(monday.plusDays(2), "08:20:00");
        punch(monday.plusDays(5), "08:30:00");
        punch(monday.plusDays(5), "17:30:00");

        mockMvc.perform(get("/api/timesheet-days")
                        .param("from", monday.toString()).param("to", monday.plusDays(6).toString())
                        .header("Authorization", anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.employee.id").value(an.getEmployeeId().toString()))
                .andExpect(jsonPath("$.data.days.length()").value(7))
                .andExpect(jsonPath("$.data.days[0].status").value("WORK"))
                .andExpect(jsonPath("$.data.days[0].scheduledStart").value(startsWith("08:30")))
                .andExpect(jsonPath("$.data.days[0].scheduledEnd").value(startsWith("17:30")))
                .andExpect(jsonPath("$.data.days[0].workedMinutes").value(490))
                .andExpect(jsonPath("$.data.days[1].status").value("LATE"))
                .andExpect(jsonPath("$.data.days[1].lateMinutes").value(1))
                .andExpect(jsonPath("$.data.days[2].status").value("MISSING_OUT"))
                .andExpect(jsonPath("$.data.days[3].status").value("ABSENT"))
                .andExpect(jsonPath("$.data.days[4].status").value("HOLIDAY"))
                .andExpect(jsonPath("$.data.days[4].paidUnits").value(0))
                .andExpect(jsonPath("$.data.days[2].paidUnits").doesNotExist())
                .andExpect(jsonPath("$.data.days[5].status").value("WORK"))
                .andExpect(jsonPath("$.data.days[6].status").value("OFF"))
                .andExpect(jsonPath("$.data.summary.paidUnits").value(3))
                .andExpect(jsonPath("$.data.summary.lateCount").value(1))
                .andExpect(jsonPath("$.data.summary.absentCount").value(1))
                .andExpect(jsonPath("$.data.summary.missingOutCount").value(1));

        assertThat(jdbcTemplate.queryForObject("select count(*) from timesheet_days where employee_id = ?",
                Integer.class, an.getEmployeeId())).isEqualTo(7);
        assertThat(jdbcTemplate.queryForObject(
                "select status from timesheet_days where employee_id = ? and work_date = ?",
                String.class, an.getEmployeeId(), monday.plusDays(1))).isEqualTo("LATE");
    }

    @Test
    void personalScheduleIsUsedFromItsEffectiveDate() throws Exception {
        // Giờ riêng 9:00 từ thứ Tư (ghi thẳng như sau khi được duyệt).
        jdbcTemplate.update("""
                insert into employee_work_schedules (employee_id, office_id, start_time, effective_from)
                values (?, ?, ?, ?)""", an.getEmployeeId(), hanoi, LocalTime.of(9, 0), monday.plusDays(2));
        punch(monday.plusDays(1), "08:50:00");
        punch(monday.plusDays(1), "17:30:00");
        punch(monday.plusDays(2), "08:50:00");
        punch(monday.plusDays(2), "18:00:00");

        mockMvc.perform(get("/api/timesheet-days")
                        .param("from", monday.plusDays(1).toString()).param("to", monday.plusDays(2).toString())
                        .header("Authorization", anToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.days[0].scheduleSource").value("OFFICE"))
                .andExpect(jsonPath("$.data.days[0].status").value("LATE"))
                .andExpect(jsonPath("$.data.days[0].lateMinutes").value(20))
                .andExpect(jsonPath("$.data.days[1].scheduleSource").value("PERSONAL"))
                .andExpect(jsonPath("$.data.days[1].scheduledStart").value(startsWith("09:00")))
                .andExpect(jsonPath("$.data.days[1].status").value("WORK"));
    }

    @Test
    void accessRules() throws Exception {
        addSpecialDay(anToken, monday, "HOLIDAY", "Nhân viên tự khai").andExpect(status().isForbidden());
        addSpecialDay(hrToken, monday, "HOLIDAY", "Lễ").andExpect(status().isOk());
        addSpecialDay(hrToken, monday, "WORKDAY", "Trùng ngày").andExpect(status().isConflict());

        mockMvc.perform(get("/api/timesheet-days")
                        .param("from", monday.toString()).param("to", monday.toString())
                        .param("employeeId", an.getEmployeeId().toString())
                        .header("Authorization", outsiderToken))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/timesheet-days")
                        .param("from", monday.toString()).param("to", monday.toString())
                        .param("employeeId", an.getEmployeeId().toString())
                        .header("Authorization", hrToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.days[0].status").value("HOLIDAY"));
        mockMvc.perform(get("/api/timesheet-days/team")
                        .param("from", monday.toString()).param("to", monday.toString())
                        .param("officeId", hanoi.toString())
                        .header("Authorization", hrToken))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/timesheet-days")
                        .param("from", monday.toString()).param("to", monday.plusDays(90).toString())
                        .header("Authorization", anToken))
                .andExpect(status().isBadRequest());
    }

    // Ngày riêng của văn phòng HN: HR văn phòng không được thêm ngày chung (O1).
    private ResultActions addSpecialDay(String token, LocalDate day, String kind, String name) throws Exception {
        return mockMvc.perform(post("/api/calendar/special-days")
                .header("Authorization", token)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"officeId":"%s","day":"%s","kind":"%s","name":"%s"}""".formatted(hanoi, day, kind, name)));
    }

    private void punch(LocalDate day, String time) {
        jdbcTemplate.update("""
                        insert into attendance_punches (employee_id, office_id, work_date, punched_at, source)
                        values (?, ?, ?, ?, 'KIOSK')""",
                an.getEmployeeId(), hanoi, day,
                Timestamp.from(day.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant()));
    }
}
