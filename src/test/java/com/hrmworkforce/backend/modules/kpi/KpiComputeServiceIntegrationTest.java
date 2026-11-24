package com.hrmworkforce.backend.modules.kpi;

import com.hrmworkforce.backend.modules.employee.repository.EmployeeRepository;
import com.hrmworkforce.backend.modules.kpi.dto.KpiCoefficient;
import com.hrmworkforce.backend.modules.kpi.enums.KpiStatus;
import com.hrmworkforce.backend.modules.kpi.service.KpiComputeService;
import com.hrmworkforce.backend.modules.kpi.service.KpiComputeService.ComputeResult;
import com.hrmworkforce.backend.modules.kpi.service.KpiQueryService;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/*
 Bước K2 (docs/agent/tasks/kpi.md): tính KPI máy theo lô. Dữ liệu theo tên mẫu của đặc tả: An làm ở hai dự án HRM
 (PM Lan) và MINHLONG (PM Minh), tháng 7/2026 (23 ngày làm việc, văn phòng mới không có ngày lễ trong tháng).
 */
@Transactional
class KpiComputeServiceIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = OrgConstants.BUSINESS_ZONE;
    private static final YearMonth JULY = YearMonth.of(2026, 7);
    private static final YearMonth AUGUST = YearMonth.of(2026, 8);

    @Autowired
    private KpiComputeService computeService;
    @Autowired
    private KpiQueryService queryService;
    @Autowired
    private PolicySettings policySettings;
    @Autowired
    private OrgTestData org;
    @Autowired
    private EmployeeRepository employeeRepository;
    @Autowired
    private JdbcTemplate jdbc;

    private UUID office;
    private UUID department;
    private UUID an;
    private UUID binh;
    private UUID lan;
    private UUID minh;
    private UUID hrm;
    private UUID minhlong;
    private int nextNumber = 1;

    @BeforeEach
    void setUp() {
        policySettings.evict();
        office = org.office("KCHN");
        department = org.department("KCDEV", false);
        an = org.employee("An", office, department, null);
        binh = org.employee("Binh", office, department, null);
        lan = org.employee("Lan", office, department, null);
        minh = org.employee("Minh", office, department, null);
        hrm = project("HRM");
        minhlong = project("MINHLONG");
    }

    @AfterEach
    void tearDown() {
        policySettings.evict();
    }

    @Test
    void anGetsTheWorkedExampleOnceBothProjectManagersHaveRated() {
        anJuly();
        paidDays(an, JULY, 22);

        computeService.compute(JULY, List.of(an));
        // Chưa ai chấm: thiếu điểm PM, trọng số chia lại cho đúng hạn và chuyên cần
        assertThat(review(an)).containsEntry("rating_projects", 2).containsEntry("rated_projects", 0);
        assertThat((BigDecimal) review(an).get("machine_coefficient")).isEqualByComparingTo("0.889");

        rate(an, hrm, lan, 4);
        rate(an, minhlong, minh, 5);
        ComputeResult result = computeService.compute(JULY, List.of(an));

        assertThat(result.computed()).isEqualTo(1);
        assertThat(result.changed()).isEqualTo(1);
        Map<String, Object> row = review(an);
        assertThat(row).containsEntry("task_minutes", 50 * 60).containsEntry("on_time_minutes", 40 * 60)
                .containsEntry("standard_days", 23).containsEntry("rating_projects", 2)
                .containsEntry("rated_projects", 2).containsEntry("status", "IN_REVIEW");
        assertThat((BigDecimal) row.get("on_time_ratio")).isEqualByComparingTo("0.8");
        assertThat((BigDecimal) row.get("paid_units")).isEqualByComparingTo("22");
        assertThat((BigDecimal) row.get("rating_score")).isEqualByComparingTo("1.1435");
        assertThat((BigDecimal) row.get("machine_coefficient")).isEqualByComparingTo("0.965");
        // Bốn task được tính, task trễ chưa xong không có ngày xong
        assertThat(jdbc.queryForList("""
                select t.task_key || ':' || t.on_time || ':' || (t.completed_at is null)
                from kpi_review_tasks t join kpi_reviews r on r.id = t.review_id
                where r.employee_id = ? order by t.task_key
                """, String.class, an)).containsExactly("HRM-1:true:false", "HRM-2:false:true",
                "MINHLONG-3:true:false", "MINHLONG-4:false:false");

        Map<UUID, KpiCoefficient> coefficients = queryService.coefficientsOf(List.of(an, binh), JULY);
        assertThat(coefficients.get(an)).satisfies(c -> {
            assertThat(c.status()).isEqualTo(KpiStatus.IN_REVIEW);
            assertThat(c.coefficient()).isEqualByComparingTo("0.965");
            assertThat(c.reason()).isEqualTo(KpiCoefficient.REASON_NOT_LOCKED);
        });
        assertThat(coefficients.get(binh)).isEqualTo(
                new KpiCoefficient(null, KpiStatus.NOT_STARTED, KpiCoefficient.REASON_NOT_COMPUTED));
    }

    @Test
    void parentCommonAndCancelledTasksAreNotCounted() {
        UUID parent = task(hrm, an, 600, JULY.atDay(20), "DONE", JULY.atDay(10), null);
        task(hrm, an, 120, JULY.atDay(20), "DONE", JULY.atDay(9), parent);
        UUID common = task(hrm, an, 60, JULY.atDay(20), "DONE", JULY.atDay(10), null);
        jdbc.update("update work_items set is_common = true where id = ?", common);
        task(hrm, an, 60, JULY.atDay(15), "CANCELLED", null, null);
        // Backlog chưa có hạn: bỏ khỏi tỷ lệ đúng hạn
        task(hrm, an, 300, null, "DONE", JULY.atDay(12), null);

        computeService.compute(JULY, List.of(an));

        assertThat(review(an)).containsEntry("task_minutes", 120).containsEntry("on_time_minutes", 120)
                .containsEntry("rating_projects", 1);
        assertThat(jdbc.queryForObject("""
                select count(*) from kpi_review_tasks t join kpi_reviews r on r.id = t.review_id
                where r.employee_id = ?
                """, Integer.class, an)).isEqualTo(1);
    }

    @Test
    void aTaskReopenedAndDoneAgainNextMonthCountsOnlyInItsFirstMonth() {
        UUID reopened = task(hrm, an, 480, JULY.atDay(20), "DONE", JULY.atDay(18), null);
        event(reopened, "STATUS_CHANGED", "IN_PROGRESS", "DONE", JULY.atDay(18));
        event(reopened, "STATUS_CHANGED", "DONE", "IN_PROGRESS", AUGUST.atDay(2));
        event(reopened, "STATUS_CHANGED", "IN_PROGRESS", "DONE", AUGUST.atDay(4));
        jdbc.update("update work_items set completed_at = ? where id = ?", at(AUGUST.atDay(4)), reopened);

        computeService.compute(JULY, List.of(an));
        computeService.compute(AUGUST, List.of(an));

        assertThat(review(an, JULY)).containsEntry("task_minutes", 480).containsEntry("on_time_minutes", 480);
        assertThat(review(an, AUGUST)).containsEntry("task_minutes", 0);
        assertThat(review(an, AUGUST).get("on_time_ratio")).isNull();
    }

    @Test
    void recomputingWithTheSameDataChangesNothing() {
        anJuly();
        paidDays(an, JULY, 22);
        rate(an, hrm, lan, 4);

        ComputeResult first = computeService.compute(JULY, List.of(an));
        long version = (Long) review(an).get("version");
        ComputeResult second = computeService.compute(JULY, List.of(an));

        assertThat(first.changed()).isEqualTo(1);
        assertThat(second.changed()).isZero();
        assertThat(review(an)).containsEntry("version", version);
        assertThat(jdbc.queryForObject("select count(*) from kpi_reviews where employee_id = ?", Integer.class, an))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("""
                select count(*) from kpi_review_tasks t join kpi_reviews r on r.id = t.review_id
                where r.employee_id = ?
                """, Integer.class, an)).isEqualTo(4);
    }

    @Test
    void aLockedReviewAndALockedMonthAreNeverOverwritten() {
        anJuly();
        paidDays(an, JULY, 22);
        computeService.compute(JULY, List.of(an, binh));
        BigDecimal machine = (BigDecimal) review(an).get("machine_coefficient");
        jdbc.update("""
                update kpi_reviews set status = 'LOCKED', locked_at = now(), locked_by_employee_id = ?,
                    adjusted_coefficient = 1.1, adjust_reason = 'Carried the release'
                where employee_id = ?
                """, lan, an);
        // Dữ liệu đổi sau khi khóa
        task(hrm, an, 600, JULY.atDay(25), "DONE", JULY.atDay(30), null);
        rate(an, hrm, lan, 1);

        ComputeResult result = computeService.compute(JULY, List.of(an, binh));

        assertThat(result.lockedSkipped()).isEqualTo(1);
        assertThat(result.computed()).isEqualTo(1);
        assertThat((BigDecimal) review(an).get("machine_coefficient")).isEqualByComparingTo(machine);
        assertThat(jdbc.queryForObject("""
                select count(*) from kpi_review_tasks t join kpi_reviews r on r.id = t.review_id
                where r.employee_id = ?
                """, Integer.class, an)).isEqualTo(4);
        assertThat(queryService.coefficientsOf(List.of(an), JULY).get(an)).isEqualTo(
                new KpiCoefficient(new BigDecimal("1.100"), KpiStatus.LOCKED, KpiCoefficient.REASON_ADJUSTED));

        // Cả tháng đã khóa: không ghi gì, kể cả dòng chưa khóa
        jdbc.update("update kpi_reviews set standard_days = 1 where employee_id = ?", binh);
        jdbc.update("update kpi_periods set status = 'LOCKED', locked_at = now() where period_month = ?",
                JULY.atDay(1));
        assertThat(computeService.compute(JULY, List.of(binh)).periodLocked()).isTrue();
        assertThat(review(binh)).containsEntry("standard_days", 1);
    }

    @Test
    void targetsAreReadForTheMonthAndTheOffice() {
        task(hrm, an, 600, JULY.atDay(20), "DONE", JULY.atDay(10), null);
        task(hrm, an, 400, JULY.atDay(5), "DONE", JULY.atDay(10), null);
        jdbc.update("""
                insert into policy_values (policy_key, office_id, value, valid_from)
                values ('kpi.target_on_time', ?, '0.8', date '2026-07-01'),
                       ('kpi.target_on_time', null, '1', date '2026-08-01')
                """, office);
        policySettings.evict();

        computeService.compute(JULY, List.of(an));

        // 0,6 / 0,8 = 0,75 theo mức đạt của văn phòng hiệu lực từ 1/7; mức 1,0 từ 1/8 chưa áp
        assertThat((BigDecimal) review(an).get("on_time_score")).isEqualByComparingTo("0.75");
    }

    @Test
    void attendanceUsesOnlyTheDaysThePersonWasEmployed() {
        // Bình vào làm 16/7: 12 ngày làm việc từ 16/7 tới 31/7
        var employee = employeeRepository.findById(binh).orElseThrow();
        employee.setHireDate(JULY.atDay(16));
        employeeRepository.saveAndFlush(employee);
        UUID later = org.employee("Chi", office, department, null);
        var chi = employeeRepository.findById(later).orElseThrow();
        chi.setHireDate(AUGUST.atDay(3));
        employeeRepository.saveAndFlush(chi);
        for (LocalDate day = JULY.atDay(16); !day.isAfter(JULY.atEndOfMonth()); day = day.plusDays(1)) {
            if (day.getDayOfWeek().getValue() < DayOfWeek.SATURDAY.getValue()) {
                paidDay(binh, day);
            }
        }

        ComputeResult result = computeService.compute(JULY, List.of(binh, later));

        assertThat(result.notEmployed()).isEqualTo(1);
        assertThat(review(binh)).containsEntry("standard_days", 12);
        assertThat((BigDecimal) review(binh).get("attendance_ratio")).isEqualByComparingTo("1");
        // Chỉ còn chuyên cần: 1,0 / 0,95
        assertThat((BigDecimal) review(binh).get("machine_coefficient")).isEqualByComparingTo("1.053");
        assertThat(jdbc.queryForObject("select count(*) from kpi_reviews where employee_id = ?", Integer.class,
                later)).isZero();
    }

    @Test
    void aThousandPeopleAreComputedInOneBatch() {
        jdbc.update("""
                insert into employees (full_name, work_email, office_id, department_id, position_id, level,
                                       employment_type, status, hire_date)
                select 'Perf ' || g, 'kpi.perf' || g || '@kpi.test', ?, ?, gen_random_uuid(), 'MIDDLE', 'FULL_TIME',
                       'ACTIVE', date '2025-01-06'
                from generate_series(1, 1000) g
                """, office, department);
        List<UUID> ids = jdbc.queryForList("select id from employees where work_email like 'kpi.perf%@kpi.test'",
                UUID.class);
        jdbc.update("""
                insert into work_items (project_id, number, task_key, title, status, assignee_employee_id,
                                        estimate_minutes, due_date, completed_at)
                select ?, 1000 + row_number() over (), 'HRM-' || (1000 + row_number() over ()), 'Việc', 'DONE', e.id,
                       480, date '2026-07-20', ('2026-07-' || lpad((10 + k)::text, 2, '0') || ' 10:00+07')::timestamptz
                from employees e, generate_series(0, 15, 15) k
                where e.work_email like 'kpi.perf%@kpi.test'
                """, hrm);
        jdbc.update("""
                insert into timesheet_days (employee_id, work_date, office_id, day_type, status, paid_units, computed_at)
                select e.id, d::date, ?, 'WORKING_DAY', 'WORK', 1.0, now()
                from employees e, generate_series(date '2026-07-01', date '2026-07-31', interval '1 day') d
                where e.work_email like 'kpi.perf%@kpi.test' and extract(isodow from d) < 6
                """, office);

        long started = System.nanoTime();
        ComputeResult result = computeService.compute(JULY, ids);
        long millis = (System.nanoTime() - started) / 1_000_000;

        assertThat(result.computed()).isEqualTo(1000);
        assertThat(millis).as("compute time in ms").isLessThan(15_000);
        // Một task đúng hạn (xong 10/7), một trễ (xong 25/7, hạn 20/7); công đủ 23 / 23; chưa ai chấm:
        // (0,5 x 0,5 / 0,95 + 0,2 x 1 / 0,95) / 0,7 = 0,677
        assertThat(jdbc.queryForList("""
                select distinct r.on_time_ratio::text || ':' || r.standard_days || ':' || r.machine_coefficient::text
                from kpi_reviews r where r.employee_id in (select id from employees where work_email like 'kpi.perf%')
                """, String.class)).containsExactly("0.5000:23:0.677");
        assertThat(jdbc.queryForObject("""
                select count(*) from kpi_review_tasks t join kpi_reviews r on r.id = t.review_id
                join employees e on e.id = r.employee_id where e.work_email like 'kpi.perf%'
                """, Integer.class)).isEqualTo(2000);
    }

    // ===== Dữ liệu An tháng 7: HRM 26 giờ đúng hạn + 4 giờ trễ chưa xong; MINHLONG 14 giờ đúng hạn + 6 giờ trễ

    private void anJuly() {
        task(hrm, an, 26 * 60, JULY.atDay(20), "DONE", JULY.atDay(15), null);
        task(hrm, an, 4 * 60, JULY.atDay(24), "IN_PROGRESS", null, null);
        task(minhlong, an, 14 * 60, JULY.atDay(10), "DONE", JULY.atDay(10), null);
        task(minhlong, an, 6 * 60, JULY.atDay(13), "DONE", JULY.atDay(17), null);
    }

    private UUID project(String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into projects (id, code, name, type, owner_department_id, office_id, start_date)
                values (?, ?, ?, 'INTERNAL', ?, ?, date '2026-01-01')
                """, id, code, "Project " + code, department, office);
        return id;
    }

    private UUID task(UUID project, UUID assignee, int baseline, LocalDate due, String status, LocalDate doneOn,
                      UUID parent) {
        int number = nextNumber++;
        String code = project.equals(hrm) ? "HRM" : "MINHLONG";
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into work_items (id, project_id, number, task_key, parent_id, title, status, assignee_employee_id,
                                        estimate_minutes, due_date, completed_at, baseline_estimate_minutes,
                                        baseline_due_date, baseline_set_at)
                values (?, ?, ?, ?, ?, 'Việc', ?, ?, ?, ?, ?, ?, ?, ?)
                """, id, project, number, code + "-" + number, parent, status, assignee, baseline, due,
                doneOn == null ? null : at(doneOn), baseline, due, due == null ? null : at(JULY.atDay(1)));
        return id;
    }

    private void event(UUID task, String kind, String from, String to, LocalDate day) {
        jdbc.update("""
                insert into work_item_history (work_item_id, project_id, kind, from_value, to_value, occurred_at)
                select id, project_id, ?, ?, ?, ? from work_items where id = ?
                """, kind, from, to, at(day), task);
    }

    private void rate(UUID employee, UUID project, UUID rater, int rating) {
        UUID period = jdbc.queryForObject("""
                insert into kpi_periods (period_month) values (?)
                on conflict (period_month) do update set period_month = excluded.period_month returning id
                """, UUID.class, JULY.atDay(1));
        jdbc.update("""
                insert into kpi_project_ratings (period_id, employee_id, project_id, rater_employee_id, rating, rated_at)
                values (?, ?, ?, ?, ?, now())
                on conflict (period_id, employee_id, project_id) do update set rating = excluded.rating
                """, period, employee, project, rater, rating);
    }

    // Công đủ một ngày cho các ngày thứ Hai-Sáu đầu tiên của tháng.
    private void paidDays(UUID employee, YearMonth month, int count) {
        int added = 0;
        for (LocalDate day = month.atDay(1); added < count; day = day.plusDays(1)) {
            if (day.getDayOfWeek().getValue() < DayOfWeek.SATURDAY.getValue()) {
                paidDay(employee, day);
                added++;
            }
        }
    }

    private void paidDay(UUID employee, LocalDate day) {
        jdbc.update("""
                insert into timesheet_days (employee_id, work_date, office_id, day_type, status, paid_units, computed_at)
                values (?, ?, ?, 'WORKING_DAY', 'WORK', 1.0, now())
                """, employee, day, office);
    }

    private Map<String, Object> review(UUID employee) {
        return review(employee, JULY);
    }

    private Map<String, Object> review(UUID employee, YearMonth month) {
        return jdbc.queryForMap("""
                select r.* from kpi_reviews r join kpi_periods p on p.id = r.period_id
                where r.employee_id = ? and p.period_month = ?
                """, employee, month.atDay(1));
    }

    private static Timestamp at(LocalDate day) {
        return Timestamp.from(day.atTime(10, 0).atZone(ZONE).toInstant());
    }
}
