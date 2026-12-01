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
    private static final FileSystemResource ORG = new FileSystemResource("scripts/dev/demo-org-chart.sql");
    private static final List<String> TABLES = List.of(
            "offices", "departments", "teams", "positions", "employees", "users", "user_roles", "skills",
            "employee_skills", "projects", "project_members", "work_items", "employment_contracts",
            "contract_salaries", "attendance_punches", "timesheet_days", "leave_requests", "remote_work_requests",
            "timesheet_periods", "overtime_requests", "kpi_periods", "kpi_reviews", "payroll_periods", "payslips");
    private static final Map<String, Integer> OFFICE_SIZES = Map.of("HN", 60, "HCM", 55, "DN", 35);
    private static final String PASSWORD = "Password123";

    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PasswordEncoder encoder;

    // Test dùng context riêng vì SQL tự COMMIT và API ghi phiên, lương và công. Đóng context xóa container riêng.
    @Test
    @DirtiesContext
    @DisplayName("D-1, D-2, D-3, D-4, D-5, D-6, D-7 — seed sạch, seed sau org-chart và kiểm tra qua API")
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

        run(CLOUD);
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
        assertPayroll(current.minusMonths(1), hr);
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
        runSql(CLOUD.getContentAsString(StandardCharsets.UTF_8).replace("current_date", "DATE '" + replayDate + "'"));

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

    private Map<String, Long> assertRepeatable(String label) throws Exception {
        long first = run(CLOUD);
        Map<String, Long> before = counts();
        long second = run(CLOUD);
        assertThat(counts()).isEqualTo(before);
        System.out.printf("C1 %s seed ms first=%.1f second=%.1f%n", label, first / 1e6, second / 1e6);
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
                select count(*) from (select employee_id from project_members group by employee_id
                having sum(allocation_percent) > 100) overloaded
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
        assertThat(count("""
                select count(*) from users where status = 'ACTIVE' and email_verified_at is not null
                    and (employee_id is null) = (email = 'admin@demo.local')
                """)).isEqualTo(rolesByEmail.size());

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
                .andExpect(jsonPath("$.data.summary.overloadedCount").value(2))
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
        for (String code : List.of("KPI_FIRST_MONTH", "KPI_NOT_LOCKED", "KPI_MISSING")) {
            long total = count("""
                    select count(*) from payslips p cross join lateral jsonb_array_elements(p.warnings) w
                    where w->>'code' = ?
                    """, code);
            assertThat(total).as(code).isPositive();
            warnings.put(code, total);
        }
        assertThat(warnings.get("KPI_FIRST_MONTH")).isEqualTo(4);
        System.out.printf("C1 payroll %s contracts=%d payslips=%d elapsed_ms=%.1f warnings=%s%n",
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
            ScriptUtils.executeSqlScript(connection, new EncodedResource(script, StandardCharsets.UTF_8));
        }
        return System.nanoTime() - start;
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
