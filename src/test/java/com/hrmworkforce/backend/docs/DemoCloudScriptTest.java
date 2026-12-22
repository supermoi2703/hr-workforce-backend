package com.hrmworkforce.backend.docs;

import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@TestPropertySource(properties = "demo.cloud.test.isolated=true")
class DemoCloudScriptTest extends AbstractIntegrationTest {

    private static final FileSystemResource CLOUD = new FileSystemResource("scripts/dev/demo-cloud.sql");
    private static final FileSystemResource REFRESH = new FileSystemResource("scripts/dev/demo-cloud-refresh.sql");
    private static final FileSystemResource FILL = new FileSystemResource("scripts/dev/demo-cloud-status-fill.sql");
    private static final FileSystemResource KPI = new FileSystemResource("scripts/dev/demo-cloud-kpi.sql");
    private static final FileSystemResource TWO_LEVEL = new FileSystemResource("scripts/dev/demo-cloud-two-level.sql");
    private static final FileSystemResource ORG = new FileSystemResource("scripts/dev/demo-org-chart.sql");
    private static final List<String> TABLES = List.of(
            "offices", "departments", "teams", "positions", "employees", "users", "user_roles", "skills",
            "employee_skills", "projects", "project_members", "work_items", "employment_contracts",
            "contract_salaries", "attendance_punches", "timesheet_days", "leave_requests", "remote_work_requests",
            "timesheet_periods", "overtime_requests", "kpi_periods", "kpi_reviews", "payroll_periods", "payslips",
            "kpi_project_ratings", "kpi_review_tasks",
            "work_item_history", "work_item_links", "worklogs", "announcements", "approval_requests",
            "approval_step_approvers", "approval_history");
    // Kể cả người đã nghỉ trong 12 tháng (C2); người đang làm là HN 58, HCM 54, DN 34.
    private static final Map<String, Integer> OFFICE_SIZES = Map.of("HN", 65, "HCM", 61, "DN", 41);
    // Ngày cố định cho các kịch bản theo dòng thời gian (C2), không phụ thuộc ngày chạy test.
    private static final LocalDate TIMELINE_DAY = LocalDate.of(2026, 12, 2);
    private static final LocalDate DEFENSE_DAY = LocalDate.of(2026, 12, 27);
    private static final String VINAPAY = "00000000-0000-0000-f008-000000000001";
    private static final String PASSWORD = "Password123";

    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;

    @Test
    @DirtiesContext
    @DisplayName("P3-SEED Mở tháng trước, tạo hai văn phòng đã chốt và khởi tạo lại kỳ lương")
    void twoLevelOverlayIsRepeatableWithExistingPayroll() throws Exception {
        seed(TIMELINE_DAY);
        YearMonth month = YearMonth.from(TIMELINE_DAY).minusMonths(1);
        LocalDate start = month.atDay(1);
        assertThat(jdbc.queryForObject("select status from timesheet_periods where period_month = ?",
                String.class, start)).isEqualTo("LOCKED");
        String token = JsonPath.read(login("hr.company@demo.local"), "$.data.accessToken");
        assertPayroll(month, token);
        assertThat(count("select count(*) from payslips s join payroll_periods p on p.id = s.period_id "
                + "where p.period_month = ?", start)).isPositive();
        for (int run = 0; run < 2; run++) {
            runSql(withDate(TWO_LEVEL, TIMELINE_DAY));
            assertThat(jdbc.queryForObject("select status from timesheet_periods where period_month = ?",
                    String.class, start)).isEqualTo("OPEN");
            assertThat(jdbc.queryForMap("""
                    select status, locked_at, calculated_at, approval_request_id, published_at, summary
                    from payroll_periods where period_month = ?
                    """, start)).containsEntry("status", "OPEN").containsEntry("locked_at", null)
                    .containsEntry("calculated_at", null).containsEntry("approval_request_id", null)
                    .containsEntry("published_at", null).containsEntry("summary", null);
            assertThat(count("select count(*) from payslips")).isZero();
            assertThat(count("select count(*) from payslip_lines")).isZero();
            assertThat(count("select count(*) from payroll_status_log")).isZero();
            assertThat(count("select count(*) from timesheet_office_closings where period_month = ?", start))
                    .isEqualTo(2);
            assertThat(jdbc.queryForList("""
                    select o.code from timesheet_office_closings c join offices o on o.id = c.office_id
                    where c.period_month = ? and c.reopened_at is null order by o.code
                    """, String.class, start)).containsExactly("DN", "HCM");
            assertThat(count("""
                    select count(*) from timesheet_office_closing_employees f
                    join employees e on e.id = f.employee_id join offices o on o.id = e.office_id
                    where f.period_month = ? and o.code in ('DN', 'HCM')
                    """, start)).isEqualTo(count("""
                    select count(*) from employees e join offices o on o.id = e.office_id
                    where o.code in ('DN', 'HCM') and e.hire_date <= ?
                    and (e.termination_date is null or e.termination_date >= ?)
                    """, month.atEndOfMonth(), start));
            assertThat(count("""
                    select count(*) from timesheet_days t join employees e on e.id = t.employee_id
                    join offices o on o.id = e.office_id where t.work_date between ? and ?
                    and t.status = 'MISSING_OUT' and t.paid_units is null and o.code = 'HN'
                    """, start, month.atEndOfMonth())).isEqualTo(3);
            assertThat(count("""
                    select count(*) from timesheet_days t join employees e on e.id = t.employee_id
                    join offices o on o.id = e.office_id where t.work_date between ? and ?
                    and t.status = 'MISSING_OUT' and t.paid_units is null and o.code in ('DN', 'HCM')
                    """, start, month.atEndOfMonth())).isZero();
            assertThat(count("""
                    select count(*) from overtime_requests r join employees e on e.id = r.employee_id
                    join offices o on o.id = e.office_id where r.work_date between ? and ?
                    and r.status in ('WAIT_EMPLOYEE', 'WAIT_APPROVAL') and o.code in ('DN', 'HCM')
                    """, start, month.atEndOfMonth())).isZero();
            assertThat(count("""
                    select count(distinct c.note) from timesheet_confirmations c join employees e on e.id = c.employee_id
                    join offices o on o.id = e.office_id where c.period_month = ? and c.kind = 'DISPUTE'
                    and c.handled_at is null and o.code = 'HN'
                    """, start)).isEqualTo(3);
            assertThat(count("""
                    select count(*) from timesheet_confirmations c join employees e on e.id = c.employee_id
                    join offices o on o.id = e.office_id where c.period_month = ? and c.kind = 'CONFIRM' and o.code = 'HN'
                    """, start)).isPositive();
        }
    }

    // Test dùng context riêng vì SQL tự COMMIT và API ghi phiên, lương và công. Đóng context xóa container riêng.
    @Test
    @DirtiesContext
    @DisplayName("D-1..D-7, E-1, E-9 — seed + refresh trên DB sạch, sau org-chart và kiểm tra qua API")
    void demoCloudScenarios() throws Exception {
        Map<String, Long> empty = counts();
        assertThat(empty).allSatisfy((table, count) -> assertThat(count).as(table).isZero());

        Map<String, Long> clean = assertRepeatable("Flyway");
        assertThat(count("""
                select count(*) from employees where work_email in
                ('ha.pham@demo.local', 'binh.trinh@demo.local', 'an.nguyen@demo.local')
                """)).isEqualTo(3);
        assertOrganization();
        long size = count("select pg_database_size(current_database())");
        assertThat(size).isLessThan(100_000_000L);
        System.out.println("C1 database size in bytes = " + size);

        runCleanup(true);
        assertThat(counts()).isEqualTo(empty);
        run(ORG);
        Map<String, Long> org = counts();
        assertThat(assertRepeatable("Flyway + org-chart")).isEqualTo(clean);
        assertThat(count("""
                select count(*) from employees where work_email in ('hr@test.com', 'manager@test.com', 'employee@test.com')
                """)).isEqualTo(3);
        assertOrganization();
        runCleanup(false);
        assertThat(counts()).isEqualTo(org);

        seed(null);
        LocalDate today = jdbc.queryForObject(
                "select (current_timestamp at time zone 'Asia/Ho_Chi_Minh')::date", LocalDate.class);
        YearMonth current = YearMonth.from(today);
        assertThat(count("select count(*) from payroll_periods")).isZero();
        System.out.println("C1 employee statuses " + jdbc.queryForList(
                "select status, count(*) as people from employees group by status order by status"));
        System.out.println("C1 KPI " + jdbc.queryForList(
                "select status, count(*) as reviews from kpi_reviews group by status order by status"));
        assertThat(jdbc.queryForList("select status from timesheet_periods order by period_month", String.class))
                .containsExactly("LOCKED", "LOCKED", "LOCKED", "OPEN");
        assertThat(count("select count(*) from timesheet_days where work_date >= ?", today)).isZero();
        assertThat(count("""
                select count(*) from timesheet_days t
                where (t.status in ('LEAVE_PAID', 'LEAVE_UNPAID') and not exists (
                    select 1 from leave_requests l where l.employee_id = t.employee_id and l.status = 'APPROVED'
                    and t.work_date between l.start_date and l.end_date))
                or (t.status = 'REMOTE' and not exists (
                    select 1 from remote_work_requests r where r.employee_id = t.employee_id and r.status = 'APPROVED'
                    and r.work_date = t.work_date))
                """)).isZero();

        Map<String, String> tokens = loginAccounts();
        String hr = tokens.get("hr.company@demo.local");
        assertDashboardAndCurrentTimesheet(today, hr, tokens.get("employee1.hn@demo.local"));
        assertDashboards(hr, tokens.get("pm.hn@demo.local"));
        assertPayroll(current.minusMonths(1), hr);
    }

    // Ứng dụng tự ghi dòng ABSENT khi có người mở màn hình công của ngày chưa có dòng; refresh phải dựng lại ngày đó.
    @Test
    @DirtiesContext
    @DisplayName("Refresh thay dòng ABSENT do ứng dụng tạo, giữ dòng đã có người xử lý")
    void refreshReplacesEmptyAbsentRows() throws Exception {
        seed(TIMELINE_DAY);
        LocalDate day = TIMELINE_DAY.minusDays(1);
        assertThat(jdbc.queryForObject("select status from timesheet_periods where period_month = ?",
                String.class, day.withDayOfMonth(1))).isEqualTo("OPEN");
        List<UUID> people = jdbc.queryForList("""
                select employee_id from timesheet_days where work_date = ? and status = 'WORK'
                order by employee_id limit 11
                """, UUID.class, day);
        assertThat(people).hasSize(11);
        UUID hr = jdbc.queryForObject("select id from users where email = 'hr.company@demo.local'", UUID.class);
        for (UUID person : people) {
            jdbc.update("delete from attendance_punches where employee_id = ? and work_date = ?", person, day);
            jdbc.update("""
                    update timesheet_days set id = ?, status = 'ABSENT', first_in = null, last_out = null,
                           late_minutes = 0, worked_minutes = 0, paid_units = 0
                    where employee_id = ? and work_date = ?
                    """, UUID.randomUUID(), person, day);
        }
        UUID handled = people.getFirst();
        jdbc.update("update timesheet_days set updated_by = ? where employee_id = ? and work_date = ?",
                hr, handled, day);

        for (int run = 0; run < 2; run++) {
            runSql(withDate(REFRESH, TIMELINE_DAY));
            assertThat(count("select count(*) from timesheet_days where work_date = ? and status = 'ABSENT'", day))
                    .as("ABSENT còn lại sau lần chạy %d", run + 1).isEqualTo(1);
            assertThat(jdbc.queryForObject("""
                    select status from timesheet_days where employee_id = ? and work_date = ?
                    """, String.class, handled, day)).isEqualTo("ABSENT");
            for (UUID person : people.subList(1, people.size())) {
                assertThat(jdbc.queryForObject("""
                        select status from timesheet_days where employee_id = ? and work_date = ?
                        """, String.class, person, day)).isEqualTo("WORK");
                assertThat(count("select count(*) from attendance_punches where employee_id = ? and work_date = ?",
                        person, day)).isEqualTo(2);
            }
        }
    }

    @Test
    @DirtiesContext
    @DisplayName("D-1, D-6 — mã tổ chức có sẵn và bảng công OPEN tại ngày 12")
    void existingCodesAndMidMonthTimesheet() throws Exception {
        runSql("""
                insert into offices (id, code, name, min_wage_region)
                values ('00000000-0000-0000-bc01-000000000001', 'HN', 'HN Existing', 'III');
                insert into departments (id, code, name)
                values ('00000000-0000-0000-bc01-000000000002', 'PTPM', 'PTPM Existing');
                insert into teams (id, code, name, department_id)
                values ('00000000-0000-0000-bc01-000000000003', 'BACKEND', 'Backend Existing',
                        '00000000-0000-0000-bc01-000000000002');
                insert into positions (id, code, name)
                values ('00000000-0000-0000-bc01-000000000004', 'DEV', 'DEV Existing');
                insert into skills (id, code, name, category)
                values ('00000000-0000-0000-bc01-000000000005', 'JAVA', 'Java Existing', 'PROGRAMMING_LANGUAGE');
                insert into users (id, email, password_hash, display_name, status)
                values ('00000000-0000-0000-f002-000000000018', 'admin@demo.local', 'fixture', 'Admin Existing', 'DISABLED');
                """);
        LocalDate replayDate = jdbc.queryForObject("select current_date", LocalDate.class)
                .minusMonths(1).withDayOfMonth(12);
        seed(replayDate);

        assertThat(jdbc.queryForMap("""
                select o.name as office, o.min_wage_region, d.name as department, t.name as team,
                       t.lead_employee_id, pos.name as position, s.name as skill
                from employees e
                join offices o on o.id = e.office_id
                join departments d on d.id = e.department_id
                join teams t on t.id = e.team_id
                join positions pos on pos.id = e.position_id
                join employee_skills es on es.employee_id = e.id
                join skills s on s.id = es.skill_id and s.code = 'JAVA'
                where e.id = '00000000-0000-0000-f001-000000000004'
                """)).containsEntry("office", "HN Existing").containsEntry("min_wage_region", "III")
                .containsEntry("department", "PTPM Existing").containsEntry("team", "Backend Existing")
                .containsEntry("lead_employee_id", null).containsEntry("position", "DEV Existing")
                .containsEntry("skill", "Java Existing");
        assertThat(jdbc.queryForObject("select display_name from users where email = 'admin@demo.local'", String.class))
                .isEqualTo("Admin Existing");
        assertThat(count("""
                select count(*) from user_roles where user_id = '00000000-0000-0000-f002-000000000018'
                """)).isZero();

        LocalDate start = replayDate.withDayOfMonth(1);
        assertThat(jdbc.queryForObject("select status from timesheet_periods where period_month = ?",
                String.class, start)).isEqualTo("OPEN");
        long days = count("select count(*) from timesheet_days where work_date >= ?", start);
        assertThat(days).isPositive();
        assertThat(count("select count(*) from timesheet_days where work_date >= ?", replayDate)).isZero();

        String login = login("employee2.hn@demo.local");
        String token = JsonPath.read(login, "$.data.accessToken");
        UUID employee = jdbc.queryForObject("select employee_id from users where email = 'employee2.hn@demo.local'",
                UUID.class);
        long punches = count("select count(*) from attendance_punches where employee_id = ? and work_date >= ?",
                employee, start);
        assertThat(punches).isPositive();
        String response = mockMvc.perform(get("/api/timesheet-days").header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                        .param("from", start.toString()).param("to", replayDate.minusDays(1).toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.paidUnits").isNumber())
                .andReturn().getResponse().getContentAsString();
        Number paidUnits = JsonPath.read(response, "$.data.summary.paidUnits");
        assertThat(paidUnits.doubleValue()).isPositive();
        System.out.printf("C1 replay %s OPEN days=%d, employee punches=%d, HTTP 200 paid_units=%s%n",
                replayDate, days, punches, paidUnits);
    }

    @Test
    @DirtiesContext
    @DisplayName("E-2, E-3, E-4, E-7 tại 02/12/2026; E-6 sửa tay qua API; E-5 giả lập ngày 27/12/2026")
    void timelineScenarios() throws Exception {
        seed(TIMELINE_DAY);

        // E-2: 12 tháng tính tới tháng của ngày chạy.
        var months = jdbc.queryForList("""
                select to_char(m, 'YYYY-MM') as month,
                       (select count(*) from employees e where date_trunc('month', e.hire_date) = m
                            and e.hire_date <= ?) as hires,
                       (select count(*) from employees e where date_trunc('month', e.termination_date) = m
                            and e.termination_date <= ?) as leavers
                from generate_series(date_trunc('month', ?::date) - interval '11 months',
                                     date_trunc('month', ?::date), interval '1 month') as g(m)
                order by m
                """, TIMELINE_DAY, TIMELINE_DAY, TIMELINE_DAY, TIMELINE_DAY);
        assertThat(months).hasSize(12)
                .allSatisfy(m -> assertThat((Long) m.get("hires")).as(m.toString()).isBetween(3L, 8L));
        assertThat(months.stream().filter(m -> (Long) m.get("leavers") > 0).count()).isGreaterThanOrEqualTo(8);
        assertThat(months.stream().mapToLong(m -> (Long) m.get("hires")).max().orElse(0)).isGreaterThanOrEqualTo(6);
        long working = count("""
                select count(*) from employees
                where hire_date <= ? and (termination_date is null or termination_date > ?)
                """, TIMELINE_DAY, TIMELINE_DAY);
        assertThat(working).isBetween(140L, 150L);
        System.out.println("C2 E-2 months " + months + " working=" + working);

        // E-3: dự án theo giai đoạn (ngày tuyệt đối).
        assertThat(count("select count(*) from projects where status = 'CLOSED'")).isEqualTo(2);
        assertThat(count("select count(*) from projects where status <> 'CLOSED' and start_date > ?",
                TIMELINE_DAY.minusDays(30))).isEqualTo(2);
        assertThat(count("""
                select count(distinct project_id) from work_items
                where due_date < ? and assignee_employee_id is not null and status not in ('DONE', 'CANCELLED')
                """, TIMELINE_DAY)).isGreaterThanOrEqualTo(2);
        assertThat(count("""
                select count(*) from (select p.id from projects p join work_items w on w.project_id = p.id
                where p.status <> 'CLOSED' group by p.id having max(w.due_date) < date '2027-02-28') short_projects
                """)).isZero();
        assertThat(count("""
                select count(*) from work_items w join projects p on p.id = w.project_id
                where p.status = 'CLOSED' and w.status <> 'DONE'
                """)).isZero();

        // E-4: việc DONE ở mỗi tuần trong 12 tuần, có việc đang làm và việc bắt đầu trong tháng 02/2027.
        var weeks = jdbc.queryForList("""
                select w::date as week, (select count(*) from work_items i where i.status = 'DONE'
                    and (i.completed_at at time zone 'Asia/Ho_Chi_Minh')::date >= w::date
                    and (i.completed_at at time zone 'Asia/Ho_Chi_Minh')::date < w::date + 7) as done
                from generate_series(date_trunc('week', ?::date) - interval '11 weeks', date_trunc('week', ?::date),
                                     interval '1 week') as g(w)
                order by w
                """, TIMELINE_DAY, TIMELINE_DAY);
        assertThat(weeks).hasSize(12).allSatisfy(w -> assertThat((Long) w.get("done")).as(w.toString()).isPositive());
        assertThat(count("select count(*) from work_items where status = 'IN_PROGRESS'")).isPositive();
        assertThat(count("""
                select count(*) from work_items where status = 'TODO'
                and planned_start_date between date '2027-02-01' and date '2027-02-28'
                """)).isPositive();
        System.out.println("C2 E-4 DONE per week " + weeks);

        assertWorklogs();

        // E-6: employee1.hn tự chuyển việc TODO sớm nhất của mình sang IN_PROGRESS qua API.
        String employee = JsonPath.read(login("employee1.hn@demo.local"), "$.data.accessToken");
        var task = jdbc.queryForMap("""
                select w.id, w.version, w.due_date from work_items w join users u on u.employee_id = w.assignee_employee_id
                where u.email = 'employee1.hn@demo.local' and w.status = 'TODO' and w.type <> 'STORY'
                order by w.planned_start_date limit 1
                """);
        UUID taskId = (UUID) task.get("id");
        long versionBefore = ((Number) task.get("version")).longValue();
        assertThat(((java.sql.Date) task.get("due_date")).toLocalDate()).isBefore(DEFENSE_DAY);
        mockMvc.perform(post("/api/tasks/" + taskId + "/transitions")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + employee)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"to":"IN_PROGRESS","version":%d}
                                """.formatted(versionBefore)))
                .andExpect(status().isOk());
        long version = count("select version from work_items where id = ?", taskId);
        long history = count("select count(*) from work_item_history where work_item_id = ?", taskId);
        long worklogs = count("select count(*) from worklogs where work_item_id = ?", taskId);

        // E-5: refresh với ngày giả 27/12/2026; 26/12 là thứ Bảy nên ngày công cuối là thứ Sáu 25/12.
        long start = System.nanoTime();
        runSql(withDate(REFRESH, DEFENSE_DAY));
        System.out.printf("C2 refresh %s ms=%.1f%n", DEFENSE_DAY, (System.nanoTime() - start) / 1e6);
        assertThat(jdbc.queryForObject("select max(work_date) from timesheet_days", LocalDate.class))
                .isEqualTo(LocalDate.of(2026, 12, 25));
        assertThat(count("""
                select count(*) from work_items where type <> 'STORY' and assignee_employee_id is not null
                and due_date < ? and status <> 'DONE' and priority <> 'URGENT' and updated_by is null
                """, DEFENSE_DAY)).isZero();
        assertThat(count("select count(*) from work_items where status in ('IN_PROGRESS', 'IN_REVIEW')")).isPositive();
        assertThat(count("select count(*) from work_items where status = 'TODO' and planned_start_date > ?",
                DEFENSE_DAY)).isPositive();
        assertWorklogs();

        // E-6: việc người dùng đã sửa giữ nguyên trạng thái, không thêm lịch sử hay worklog.
        assertThat(jdbc.queryForObject("select status from work_items where id = ?", String.class, taskId))
                .isEqualTo("IN_PROGRESS");
        assertThat(count("select version from work_items where id = ?", taskId)).isEqualTo(version);
        assertThat(count("select count(*) from work_item_history where work_item_id = ?", taskId)).isEqualTo(history);
        assertThat(count("select count(*) from worklogs where work_item_id = ?", taskId)).isEqualTo(worklogs);
    }

    // E-7: không log vào ngày nghỉ / phép / cuối tuần; một người một ngày không quá 12 giờ.
    private void assertWorklogs() {
        assertThat(count("""
                select count(*) from worklogs w join timesheet_days d
                    on d.employee_id = w.employee_id and d.work_date = w.work_date
                where d.status not in ('WORK', 'LATE', 'REMOTE')
                """)).isZero();
        assertThat(count("select count(*) from worklogs where extract(isodow from work_date) > 5")).isZero();
        assertThat(count("""
                select coalesce(max(total), 0) from (select sum(minutes) as total from worklogs
                group by employee_id, work_date) per_day
                """)).isLessThanOrEqualTo(720);
    }

    // E-1: seed + refresh lần hai không đổi số dòng.
    private Map<String, Long> assertRepeatable(String label) throws Exception {
        long first = seed(null);
        Map<String, Long> before = counts();
        long second = seed(null);
        assertThat(counts()).isEqualTo(before);
        System.out.printf("C2 %s seed + refresh ms first=%.1f second=%.1f%n", label, first / 1e6, second / 1e6);
        System.out.println("C1 tables " + before);
        return before;
    }

    private void assertOrganization() {
        var offices = jdbc.queryForList("""
                select o.code, count(e.id)::int as people, count(distinct e.level)::int as levels,
                       count(distinct e.department_id)::int as departments, count(distinct e.team_id)::int as teams,
                       (select count(*) from projects pr where pr.office_id = o.id)::int as projects,
                       (select count(*) from projects pr join project_members pm on pm.project_id = pr.id
                        where pr.office_id = o.id and pm.role = 'PM')::int as pms
                from offices o join employees e on e.office_id = o.id group by o.id order by o.code
                """);
        assertThat(offices).hasSize(3).allSatisfy(office -> {
            assertThat(office.get("people")).isEqualTo(OFFICE_SIZES.get(office.get("code")));
            assertThat(office.get("levels")).isEqualTo(7);
            assertThat((Integer) office.get("departments")).isGreaterThanOrEqualTo(3);
            assertThat((Integer) office.get("teams")).isGreaterThanOrEqualTo(3);
            assertThat(office.get("projects")).isEqualTo(4);
            assertThat(office.get("pms")).isEqualTo(4);
        });
        assertThat(count("""
                select count(*) from employees where full_name ilike '%thử%' or full_name ilike '%test%'
                """)).isZero();
        assertThat(count("select count(*) - count(distinct work_email) from employees")).isZero();
        assertThat(count("""
                select count(*) from employees e
                where (select count(*) from employee_skills s where s.employee_id = e.id) not between 2 and 4
                """)).isZero();
        assertThat(count("""
                select count(*) from (select employee_id from project_members where to_date is null
                group by employee_id having sum(allocation_percent) > 100) overloaded
                """)).isEqualTo(2);
        System.out.println("C1 offices " + offices);
    }

    private Map<String, String> loginAccounts() throws Exception {
        var rolesByEmail = new LinkedHashMap<String, List<String>>();
        for (String office : List.of("hn", "hcm", "dn")) {
            rolesByEmail.put("hr." + office + "@demo.local", List.of("HR"));
            rolesByEmail.put("manager." + office + "@demo.local", List.of("MANAGER"));
            rolesByEmail.put("pm." + office + "@demo.local", List.of("MANAGER"));
            rolesByEmail.put("employee1." + office + "@demo.local", List.of("EMPLOYEE"));
            rolesByEmail.put("employee2." + office + "@demo.local", List.of("EMPLOYEE"));
        }
        rolesByEmail.put("hr.company@demo.local", List.of("HR", "HR_COMPANY"));
        rolesByEmail.put("hr.approver@demo.local", List.of("HR", "HR_COMPANY"));
        rolesByEmail.put("admin@demo.local", List.of("ADMIN"));
        // Mọi hồ sơ đang làm có đúng một tài khoản (18 tài khoản demo + tài khoản theo email công việc), cộng ADMIN.
        assertThat(count("""
                select count(*) from users where status = 'ACTIVE' and email_verified_at is not null
                    and (employee_id is null) = (email = 'admin@demo.local')
                """)).isEqualTo(count("""
                select count(*) from employees where status in ('ACTIVE', 'ONBOARDING', 'ON_LEAVE')
                """) + 1);
        assertThat(count("""
                select count(*) from employees e
                where e.status in ('ACTIVE', 'ONBOARDING', 'ON_LEAVE')
                  and not exists (select 1 from users u where u.employee_id = e.id)
                """)).isZero();
        // bui.anh.10 là PM (chức vụ CL-PM), ngo.vy.13 ở phòng Hành chính Nhân sự, ho.phuc.12 là nhân viên vận hành.
        for (var expected : Map.of("bui.anh.10@demo.local", "MANAGER", "ngo.vy.13@demo.local", "HR",
                "ho.phuc.12@demo.local", "EMPLOYEE").entrySet()) {
            assertThat(jdbc.queryForList("""
                    select r.code from users u join user_roles ur on ur.user_id = u.id join roles r on r.id = ur.role_id
                    where u.email = ?
                    """, String.class, expected.getKey())).as(expected.getKey()).containsExactly(expected.getValue());
        }
        String staffHash = jdbc.queryForObject("select password_hash from users where email = 'bui.anh.10@demo.local'",
                String.class);
        assertThat(encoder.matches(PASSWORD, staffHash)).isTrue();

        for (String office : List.of("hn", "hcm", "dn")) {
            assertThat(count("""
                    select count(*) from users u
                    join employees e on e.id = u.employee_id join offices o on e.office_id = o.id
                    left join departments d on d.head_employee_id = e.id
                    left join project_members pm on pm.employee_id = e.id and pm.role = 'PM'
                    where lower(o.code) = ? and (u.email = concat('hr.', ?, '@demo.local')
                       or (u.email = concat('manager.', ?, '@demo.local') and d.id is not null)
                       or (u.email = concat('pm.', ?, '@demo.local') and pm.id is not null)
                       or u.email in (concat('employee1.', ?, '@demo.local'), concat('employee2.', ?, '@demo.local')))
                    """, office, office, office, office, office, office)).isEqualTo(5);
        }

        var tokens = new LinkedHashMap<String, String>();
        for (var account : rolesByEmail.entrySet()) {
            String email = account.getKey();
            String hash = jdbc.queryForObject("select password_hash from users where email = ?", String.class, email);
            assertThat(encoder.matches(PASSWORD, hash)).as(email).isTrue();
            String body = login(email);
            List<String> roles = JsonPath.read(body, "$.data.user.roles");
            assertThat(roles).as(email).containsExactlyInAnyOrderElementsOf(account.getValue());
            if (email.equals("hr.approver@demo.local")) {
                List<String> permissions = JsonPath.read(body, "$.data.user.permissions");
                assertThat(permissions).contains("payroll:approve");
            }
            tokens.put(email, JsonPath.read(body, "$.data.accessToken"));
        }
        System.out.println("C1 logins HTTP 200 = " + tokens.size());
        return tokens;
    }

    @Test
    @DirtiesContext
    @DisplayName("C3 Mọi trạng thái của luồng nhiều trạng thái đều có dòng mẫu, chạy lại không nhân đôi")
    void statusFillCoversEveryStatusAndIsRepeatable() throws Exception {
        // Cần vài tuần công trong kỳ đang mở để có ngày mẫu cho giải trình, sự cố, điều chỉnh.
        LocalDate day = LocalDate.of(2026, 12, 18);
        seed(day);
        runSql(withDate(FILL, day));
        Map<String, List<String>> expected = new LinkedHashMap<>();
        expected.put("leave_requests.status", List.of("PENDING", "APPROVED", "REJECTED", "WITHDRAWN", "CANCELLED"));
        expected.put("leave_requests.cancel_status", List.of("PENDING", "APPROVED", "REJECTED", "WITHDRAWN"));
        expected.put("remote_work_requests.status", List.of("PENDING", "APPROVED", "REJECTED", "WITHDRAWN", "CANCELLED"));
        expected.put("remote_work_requests.cancel_status", List.of("PENDING", "APPROVED", "REJECTED", "WITHDRAWN"));
        expected.put("shift_change_requests.status", List.of("PENDING", "APPROVED", "REJECTED", "WITHDRAWN"));
        expected.put("allocation_requests.status", List.of("PENDING", "APPROVED", "REJECTED", "WITHDRAWN"));
        expected.put("employee_transfers.status",
                List.of("PENDING", "APPROVED", "APPLIED", "REJECTED", "WITHDRAWN", "CANCELLED"));
        expected.put("overtime_requests.status",
                List.of("WAIT_EMPLOYEE", "WAIT_APPROVAL", "ACTIVE", "REJECTED", "CANCELLED", "EXPIRED", "SETTLED"));
        expected.put("attendance_explanations.status", List.of("PENDING", "APPROVED", "REJECTED", "WITHDRAWN"));
        expected.put("attendance_incidents.status", List.of("ACTIVE", "CANCELLED"));
        expected.put("timesheet_days.paid_units_source", List.of("SCAN", "EXPLANATION", "HR_DECISION", "HR_ADJUST", "INCIDENT"));
        expected.put("timesheet_days.status", List.of("INCIDENT"));
        expected.put("timesheet_late_changes.source", List.of("EXPLANATION_APPROVED", "HR_REQUEST"));
        expected.put("attendance_explanations.applied_as", List.of("RECOMPUTED", "ADJUST_NEXT_PERIOD"));
        expected.put("announcements.status", List.of("DRAFT", "PUBLISHED", "REMOVED"));
        expected.put("sprints.status", List.of("PLANNED", "ACTIVE", "CLOSED"));
        expected.put("work_items.status", List.of("TODO", "IN_PROGRESS", "IN_REVIEW", "DONE", "CANCELLED"));
        expected.put("projects.type", List.of("TRAINING"));
        expected.put("users.status", List.of("ACTIVE", "PENDING", "LOCKED", "DISABLED"));
        expected.put("calendar_special_days.kind", List.of("EVENT"));
        expected.put("leave_balance_entries.kind", List.of("DEDUCT", "REFUND", "ADJUSTMENT"));
        expected.put("worklogs.ot_state", List.of("NONE", "WAIT", "OK"));
        expected.put("approval_requests.status", List.of("PENDING", "APPROVED", "REJECTED", "WITHDRAWN"));
        expected.put("approval_requests.type", List.of("LEAVE", "LEAVE_CANCEL", "WFH", "WFH_CANCEL", "OVERTIME",
                "SHIFT_CHANGE", "ALLOCATION", "TRANSFER", "ATTENDANCE_EXPLANATION"));
        expected.forEach((column, values) -> {
            String[] parts = column.split("\\.");
            List<String> actual = jdbc.queryForList(
                    "select distinct " + parts[1] + " from " + parts[0] + " where " + parts[1] + " is not null",
                    String.class);
            assertThat(actual).as(column).containsAll(values);
        });
        assertThat(jdbc.queryForList("select distinct kind || '/' || status from overtime_requests", String.class))
                .contains("ASSIGNED/ACTIVE", "ASSIGNED/SETTLED", "ASSIGNED/REJECTED", "ASSIGNED/CANCELLED",
                        "ASSIGNED/EXPIRED", "ASSIGNED/WAIT_EMPLOYEE", "CLAIMED/WAIT_APPROVAL", "CLAIMED/SETTLED",
                        "CLAIMED/REJECTED", "CLAIMED/CANCELLED");
        // Duyệt xong đơn đổi giờ thì có lịch riêng trỏ về đơn; từ chối thì không.
        assertThat(count("select count(*) from employee_work_schedules w join shift_change_requests s on s.id = w.request_id "
                + "where s.status = 'APPROVED'")).isPositive();
        assertThat(count("select count(*) from employee_work_schedules w join shift_change_requests s on s.id = w.request_id "
                + "where s.status <> 'APPROVED'")).isZero();
        // Mọi yêu cầu duyệt mẫu có đúng một bước và người duyệt khớp trạng thái.
        assertThat(count("""
                select count(*) from approval_requests r
                where r.id::text like '00000000-0000-0000-f017-%' and r.status in ('APPROVED', 'REJECTED', 'WITHDRAWN')
                  and r.completed_at is null
                """)).isZero();
        // Kỹ năng cho gợi ý người: gắn kỹ năng vào nhóm công việc, rồi bổ sung người có kỹ năng. Hai file chạy lại được.
        for (int run = 0; run < 2; run++) {
            run(new FileSystemResource("scripts/dev/demo-work-categories.sql"));
            run(new FileSystemResource("scripts/dev/demo-skill-coverage.sql"));
        }
        assertThat(count("select count(*) from work_category_skills")).isPositive();
        // Kỹ năng mà nhóm công việc đòi phải có ít nhất 5 người giữ, nếu không "Gợi ý người" ra 0 kết quả.
        assertThat(jdbc.queryForList("""
                select s.code from work_category_skills w join skills s on s.id = w.skill_id
                where (select count(*) from employee_skills es where es.skill_id = s.id) < 5
                """, String.class)).isEmpty();
        // Kỹ năng công nghệ chỉ thuộc về phòng kỹ thuật: người phòng khác mà có thì "Gợi ý người" đề xuất sai người.
        assertThat(jdbc.queryForList("""
                select distinct e.full_name || ' (' || d.code || '): ' || s.code
                from employee_skills es join skills s on s.id = es.skill_id
                join employees e on e.id = es.employee_id join departments d on d.id = e.department_id
                where s.category in ('PROGRAMMING_LANGUAGE', 'FRAMEWORK', 'CLOUD_DEVOPS', 'TESTING')
                  and d.code not in ('PTPM', 'CL-OPS')
                """, String.class)).isEmpty();
        // Phản hồi phiếu lương cần kỳ lương đã phát hành: tính lương T-1 qua API rồi đánh dấu đã phát hành.
        String hrToken = JsonPath.read(login("hr.company@demo.local"), "$.data.accessToken");
        assertPayroll(YearMonth.from(day).minusMonths(1), hrToken);
        jdbc.update("""
                update payroll_periods set status = 'PUBLISHED', approved_at = now(), approved_by = calculated_by,
                       published_at = now(), published_by = calculated_by
                """);
        runSql(withDate(FILL, day));
        expected.clear();
        expected.put("payslips.ack_status", List.of("PENDING", "CONFIRMED", "DISPUTED"));
        expected.put("payslip_feedback.kind", List.of("CONFIRM", "DISPUTE"));
        expected.put("payslip_feedback.status", List.of("OPEN", "RESOLVED"));
        expected.put("payslip_feedback.decision", List.of("ACCEPTED", "REJECTED"));
        expected.put("payslip_mail_logs.status", List.of("PENDING", "SENT", "FAILED"));
        expected.forEach((column, values) -> {
            String[] parts = column.split("\\.");
            assertThat(jdbc.queryForList("select distinct " + parts[1] + " from " + parts[0] + " where " + parts[1]
                    + " is not null", String.class)).as(column).containsAll(values);
        });
        Map<String, Long> before = statusFillCounts();
        runSql(withDate(FILL, day));
        assertThat(statusFillCounts()).isEqualTo(before);
        String hr = JsonPath.read(login("hr.company@demo.local"), "$.data.accessToken");
        mockMvc.perform(get("/api/approvals/inbox").header(HttpHeaders.AUTHORIZATION, "Bearer " + hr))
                .andExpect(status().isOk());
        // Khối dọn A phải xóa sạch cả các dòng ví dụ (đơn, yêu cầu duyệt, lịch riêng, thành viên dự án thêm).
        // Dữ liệu lương do API tạo không nằm trong khối dọn A, xóa theo thứ tự khóa ngoại trước khi dọn seed.
        for (String table : List.of("payslip_feedback", "payslip_mail_logs", "payroll_inputs", "payslip_lines", "payslips",
                "payroll_status_log", "payroll_periods")) {
            jdbc.update("delete from " + table);
        }
        runCleanup(true);
        assertThat(statusFillCounts()).allSatisfy((table, rows) -> assertThat(rows).as(table).isZero());
        assertThat(counts()).allSatisfy((table, rows) -> assertThat(rows).as(table).isZero());
    }

    private Map<String, Long> statusFillCounts() {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (String table : List.of("leave_requests", "remote_work_requests", "shift_change_requests",
                "employee_work_schedules", "allocation_requests", "employee_transfers", "overtime_requests",
                "approval_requests", "approval_steps", "approval_step_approvers", "approval_history",
                "attendance_explanations", "attendance_incidents", "timesheet_day_decisions",
                "timesheet_manual_adjustments", "timesheet_late_changes", "payslip_feedback", "payslip_mail_logs",
                "sprints", "work_item_comments", "leave_balance_entries", "announcements")) {
            counts.put(table, count("select count(*) from " + table));
        }
        return counts;
    }

    private String login(String email) throws Exception {
        return mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private void assertDashboardAndCurrentTimesheet(LocalDate today, String hr, String employee) throws Exception {
        String resources = mockMvc.perform(get("/api/dashboard/resources").header(HttpHeaders.AUTHORIZATION, "Bearer " + hr))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.plannedPercent").isNumber())
                .andExpect(jsonPath("$.data.summary.overloadedCount").isNumber())
                .andExpect(jsonPath("$.data.projects").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        Map<String, Object> summary = JsonPath.read(resources, "$.data.summary");
        assertThat((Integer) summary.get("benchCount")).isPositive();
        assertThat((Integer) summary.get("plannedPercent")).isPositive();
        System.out.println("C1 Resources dashboard " + summary);

        LocalDate start = today.withDayOfMonth(1);
        long seededDays = count("select count(*) from timesheet_days where work_date between ? and ?", start,
                today.minusDays(1));
        long workingDays = count("""
                select count(*) from generate_series(?::date, ?::date, interval '1 day') as d(day)
                where extract(isodow from day) between 1 and 5
                """, start, today.minusDays(1));
        if (workingDays > 0) {
            assertThat(seededDays).isPositive();
        }
        String timesheet = mockMvc.perform(get("/api/timesheet-days").header(HttpHeaders.AUTHORIZATION, "Bearer " + employee)
                        .param("from", start.toString()).param("to", today.toString()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.days").isNotEmpty())
                .andReturn().getResponse().getContentAsString();
        List<String> statuses = JsonPath.read(timesheet, "$.data.days[*].status");
        if (workingDays > 0) {
            assertThat(statuses).anyMatch(s -> List.of(
                    "WORK", "LATE", "MISSING_OUT", "LEAVE_PAID", "LEAVE_UNPAID", "REMOTE").contains(s));
        }
        System.out.printf("C1 current timesheet seeded days=%d, HTTP 200 statuses=%s%n", seededDays, statuses);
    }

    // E-9: dashboard nhân sự 12 tháng, tổng quan / chỉ số / timeline dự án, heatmap nguồn lực đều có số liệu.
    private void assertDashboards(String hr, String pm) throws Exception {
        mockMvc.perform(get("/api/dashboard/hr").header(HttpHeaders.AUTHORIZATION, "Bearer " + hr))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.months.length()").value(12));
        String project = "/api/projects/" + VINAPAY;
        mockMvc.perform(get(project + "/overview").header(HttpHeaders.AUTHORIZATION, "Bearer " + pm))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.byStatus").isNotEmpty())
                .andExpect(jsonPath("$.data.recentEvents").isNotEmpty());
        mockMvc.perform(get(project + "/metrics").header(HttpHeaders.AUTHORIZATION, "Bearer " + pm))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.throughput").isNotEmpty());
        mockMvc.perform(get(project + "/timeline").header(HttpHeaders.AUTHORIZATION, "Bearer " + pm)
                        .param("from", "2026-12-01").param("to", "2027-02-28"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.tasks").isNotEmpty());
        mockMvc.perform(get("/api/allocations/team").header(HttpHeaders.AUTHORIZATION, "Bearer " + hr))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.people").isNotEmpty());
    }

    private void assertPayroll(YearMonth month, String hr) throws Exception {
        int contracts = Math.toIntExact(count("""
                select count(distinct employee_id) from employment_contracts
                where start_date <= ? and (end_date is null or end_date >= ?)
                """, month.atEndOfMonth(), month.atDay(1)));
        String period = "/api/payroll/periods/" + month;
        mockMvc.perform(post(period + "/open").header(HttpHeaders.AUTHORIZATION, "Bearer " + hr))
                .andExpect(status().isCreated());
        mockMvc.perform(post(period + "/lock").header(HttpHeaders.AUTHORIZATION, "Bearer " + hr))
                .andExpect(status().isOk());
        long start = System.nanoTime();
        mockMvc.perform(post(period + "/calculate").header(HttpHeaders.AUTHORIZATION, "Bearer " + hr))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.payslips").value(contracts))
                .andExpect(jsonPath("$.data.errors").value(0));
        Map<String, Long> warnings = new LinkedHashMap<>();
        for (String code : List.of("KPI_NOT_LOCKED", "KPI_MISSING")) {
            long total = count("""
                    select count(*) from payslips p cross join lateral jsonb_array_elements(p.warnings) w
                    where w->>'code' = ?
                    """, code);
            warnings.put(code, total);
        }
        // T-1 còn người chưa khóa KPI, nhưng ai cũng đã có hệ số.
        assertThat(warnings.get("KPI_NOT_LOCKED")).as("KPI_NOT_LOCKED").isPositive();
        assertThat(warnings.get("KPI_MISSING")).as("KPI_MISSING").isZero();
        System.out.printf("C2 payroll %s contracts=%d payslips=%d elapsed_ms=%.1f warnings=%s%n",
                month, contracts, count("select count(*) from payslips"), (System.nanoTime() - start) / 1e6, warnings);
    }

    private Map<String, Long> counts() {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (String table : TABLES) {
            counts.put(table, count("select count(*) from " + table));
        }
        return counts;
    }

    private long count(String query, Object... params) {
        return jdbc.queryForObject(query, Long.class, params);
    }

    private long run(Resource script) throws Exception {
        long start = System.nanoTime();
        try (var connection = dataSource.getConnection()) {
            // Chạy nguyên file một lần vì script KPI có khối DO $$ chứa dấu chấm phẩy.
            ScriptUtils.executeSqlScript(connection, new EncodedResource(script, StandardCharsets.UTF_8), false, false,
                    "--", ScriptUtils.EOF_STATEMENT_SEPARATOR, "/*", "*/");
        }
        return System.nanoTime() - start;
    }

    // demo-cloud.sql, demo-cloud-refresh.sql rồi demo-cloud-kpi.sql; day khác null thì thay current_date bằng ngày đó.
    private long seed(LocalDate day) throws Exception {
        if (day == null) {
            return run(CLOUD) + run(REFRESH) + run(KPI);
        }
        long start = System.nanoTime();
        runSql(withDate(CLOUD, day));
        runSql(withDate(REFRESH, day));
        runSql(withDate(KPI, day));
        return System.nanoTime() - start;
    }

    private String withDate(Resource script, LocalDate day) throws Exception {
        return script.getContentAsString(StandardCharsets.UTF_8).replace("current_date", "DATE '" + day + "'");
    }

    private void runSql(String sql) throws Exception {
        run(new ByteArrayResource(sql.getBytes(StandardCharsets.UTF_8)));
    }

    private void runCleanup(boolean includeOrg) throws Exception {
        String sql = CLOUD.getContentAsString(StandardCharsets.UTF_8);
        String[] blocks = sql.split("(?m)^-- [AB]$", 3);
        String cleanup = blocks[1] + (includeOrg ? blocks[2].split("(?m)^-- Kết thúc", 2)[0] : "");
        runSql(cleanup.replaceAll("(?m)^-- ?", "") + "\nCOMMIT;");
    }
}
