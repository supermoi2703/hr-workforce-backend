package com.hrmworkforce.backend.modules.kpi;

import com.hrmworkforce.backend.modules.kpi.calc.KpiParams;
import com.hrmworkforce.backend.modules.kpi.service.KpiParamsProvider;
import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 Bước K1 (docs/agent/tasks/kpi.md): bảng KPI và tham số kpi.*. Mặc định đúng như phiếu, mức đạt đọc theo văn phòng và
 ngày hiệu lực, ràng buộc ở DB giữ đúng luật (điểm 1-5, không tự chấm, không tự khóa, sửa hệ số phải có lý do).
 */
@Transactional
class KpiSchemaIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private KpiParamsProvider paramsProvider;
    @Autowired
    private PolicySettings policySettings;
    @Autowired
    private OrgTestData org;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;

    private UUID office;
    private UUID an;
    private UUID lan;
    private UUID project;
    private UUID period;

    @BeforeEach
    void setUp() {
        policySettings.evict();
        office = org.office("KPHN");
        UUID department = org.department("KPDEV", false);
        an = org.employee("An", office, department, null);
        lan = org.employee("Lan", office, department, null);
        project = UUID.randomUUID();
        jdbc.update("""
                insert into projects (id, code, name, type, owner_department_id, office_id, start_date)
                values (?, 'KP', 'KPI', 'INTERNAL', ?, ?, date '2026-01-01')
                """, project, department, office);
        period = jdbc.queryForObject("insert into kpi_periods (period_month) values (date '2026-10-01') returning id",
                UUID.class);
    }

    @AfterEach
    void tearDown() {
        policySettings.evict();
    }

    @Test
    void defaultParametersMatchTheTaskCard() {
        KpiParams params = paramsProvider.resolve(YearMonth.of(2026, 10), null);

        assertThat(params.weightOnTime()).isEqualByComparingTo("0.5");
        assertThat(params.weightAttendance()).isEqualByComparingTo("0.2");
        assertThat(params.weightRating()).isEqualByComparingTo("0.3");
        assertThat(params.targetOnTime()).isEqualByComparingTo("0.95");
        assertThat(params.targetAttendance()).isEqualByComparingTo("0.95");
        assertThat(params.criterionCap()).isEqualByComparingTo("1.2");
        assertThat(params.overallCap()).isEqualByComparingTo("1.5");
        assertThat(params.minThreshold()).isEqualByComparingTo("0.5");
        assertThat(params.ratingFactors()).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("0.6"), new BigDecimal("0.8"), new BigDecimal("1.0"),
                        new BigDecimal("1.1"), new BigDecimal("1.2"));
        assertThat(paramsProvider.lockDeadline(YearMonth.of(2026, 10))).isEqualTo(LocalDate.of(2026, 11, 3));
        assertThat(paramsProvider.lockDeadline(YearMonth.of(2026, 12))).isEqualTo(LocalDate.of(2027, 1, 3));
    }

    @Test
    void targetsFollowTheOfficeAndTheEffectiveDate() {
        jdbc.update("""
                insert into policy_values (policy_key, office_id, value, valid_from)
                values ('kpi.target_on_time', ?, '0.9', date '2026-10-01'),
                       ('kpi.target_attendance', null, '0.98', date '2026-11-01')
                """, office);
        policySettings.evict();

        // Văn phòng KPHN có mức đạt riêng từ tháng 10; văn phòng khác vẫn theo công ty
        assertThat(paramsProvider.resolve(YearMonth.of(2026, 10), office).targetOnTime()).isEqualByComparingTo("0.9");
        assertThat(paramsProvider.resolve(YearMonth.of(2026, 9), office).targetOnTime()).isEqualByComparingTo("0.95");
        assertThat(paramsProvider.resolve(YearMonth.of(2026, 10), null).targetOnTime()).isEqualByComparingTo("0.95");
        // Giá trị mới của công ty chỉ áp từ tháng có hiệu lực, tháng cũ giữ số cũ
        assertThat(paramsProvider.resolve(YearMonth.of(2026, 10), office).targetAttendance())
                .isEqualByComparingTo("0.95");
        assertThat(paramsProvider.resolve(YearMonth.of(2026, 11), office).targetAttendance())
                .isEqualByComparingTo("0.98");
    }

    @Test
    void targetsAcceptOnlyTheAgreedRange() {
        assertThat(jdbc.queryForList("""
                select key || ':' || min_value || '-' || max_value || ':' || office_overridable
                from policy_definitions where key like 'kpi.target_%' order by key
                """, String.class)).containsExactly("kpi.target_attendance:0.8-1:true", "kpi.target_on_time:0.8-1:true");
        assertThat(jdbc.queryForList("select key from policy_definitions where owner_module = 'kpi' order by key",
                String.class)).containsExactly("kpi.criterion_cap", "kpi.lock_day_of_next_month",
                "kpi.rating_factor_1", "kpi.rating_factor_2", "kpi.rating_factor_3", "kpi.rating_factor_4",
                "kpi.rating_factor_5", "kpi.target_attendance", "kpi.target_on_time", "kpi.weight_attendance",
                "kpi.weight_on_time", "kpi.weight_rating");
    }

    @Test
    void ratingsAreOneToFiveAndNeverForOneself() {
        rating(an, lan, 4);
        violates(() -> rating(lan, an, 6));
        violates(() -> rating(lan, an, 0));
        violates(() -> rating(lan, lan, 3));
        // Một dòng mỗi (kỳ, người, dự án)
        violates(() -> rating(an, lan, 5));
    }

    @Test
    void oneReviewPerPersonAndMonthWithReasonedAdjustmentAndNoSelfLock() {
        UUID review = jdbc.queryForObject("insert into kpi_reviews (period_id, employee_id) values (?, ?) returning id",
                UUID.class, period, an);
        violates(() -> jdbc.update("insert into kpi_reviews (period_id, employee_id) values (?, ?)",
                period, an));
        violates(() -> jdbc.update("update kpi_reviews set adjusted_coefficient = 1.1 where id = ?",
                review));
        violates(() -> jdbc.update("""
                update kpi_reviews set status = 'LOCKED', locked_at = now(), locked_by_employee_id = employee_id
                where id = ?
                """, review));

        jdbc.update("""
                update kpi_reviews set adjusted_coefficient = 1.1, adjust_reason = 'Led the release',
                    status = 'LOCKED', locked_at = now(), locked_by_employee_id = ? where id = ?
                """, lan, review);
        // Xóa dòng KPI thì bản chụp task đi theo
        jdbc.update("""
                insert into kpi_review_tasks (review_id, task_id, task_key, project_id, baseline_minutes, no_baseline,
                                              baseline_due_date, on_time)
                values (?, ?, 'KP-1', ?, 480, false, date '2026-10-20', true)
                """, review, UUID.randomUUID(), project);
        jdbc.update("delete from kpi_reviews where id = ?", review);
        assertThat(jdbc.queryForObject("select count(*) from kpi_review_tasks where review_id = ?", Integer.class,
                review)).isZero();
    }

    @Test
    void periodsAreMonthlyWithKnownStates() {
        violates(() -> jdbc.update("insert into kpi_periods (period_month) values (date '2026-10-01')"));
        violates(() -> jdbc.update("insert into kpi_periods (period_month) values (date '2026-11-15')"));
        violates(() -> jdbc.update("update kpi_periods set status = 'LOCKED' where id = ?", period));
        assertThat(jdbc.queryForObject("select status from kpi_periods where id = ?", String.class, period))
                .isEqualTo("OPEN");
        assertThat(List.of("OPEN", "RATING", "REVIEW")).allSatisfy(status ->
                jdbc.update("update kpi_periods set status = ? where id = ?", status, period));
    }

    // Mỗi lần vi phạm chạy sau một savepoint riêng để transaction của test vẫn dùng tiếp được.
    private void violates(Runnable statement) {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            Savepoint savepoint = connection.setSavepoint();
            assertThatThrownBy(statement::run).isInstanceOf(DataIntegrityViolationException.class);
            connection.rollback(savepoint);
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    private void rating(UUID employee, UUID rater, int value) {
        jdbc.update("""
                insert into kpi_project_ratings (period_id, employee_id, project_id, rater_employee_id, rating, rated_at)
                values (?, ?, ?, ?, ?, now())
                """, period, employee, project, rater, value);
    }
}
