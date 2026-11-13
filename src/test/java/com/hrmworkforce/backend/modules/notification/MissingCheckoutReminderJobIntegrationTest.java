package com.hrmworkforce.backend.modules.notification;

import com.hrmworkforce.backend.modules.notification.job.MissingCheckoutReminderJob;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/*
 Job nhắc quên check-out. Viết từ yêu cầu: sáng nay nhắc những người hôm qua thiếu giờ ra, mỗi người một lần cho mỗi ngày,
 không nhắc ngày hôm nay hay tương lai, người không còn tài khoản hoạt động thì không nhận.
 Dữ liệu là dòng timesheet_days chèn trực tiếp. Cả test chạy trong một transaction và được rollback.
 */
@Transactional
class MissingCheckoutReminderJobIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private MissingCheckoutReminderJob job;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private Clock clock;

    private User an;
    private User binh;
    private LocalDate today;
    private LocalDate yesterday;

    @BeforeEach
    void setUp() {
        UUID office = UUID.randomUUID();
        an = people.person("mco.an@test.com", RoleCodes.EMPLOYEE, office);
        binh = people.person("mco.binh@test.com", RoleCodes.EMPLOYEE, office);
        today = LocalDate.now(clock.withZone(ZONE));
        yesterday = today.minusDays(1);
    }

    @Test
    void employeeMissingCheckoutYesterdayGetsOneReminderWithDateAndLink() {
        missingOut(an, yesterday);

        assertThat(job.run()).isEqualTo(1);

        assertThat(types(an)).containsExactly("MISSING_CHECKOUT");
        assertThat(jdbc.queryForMap("select link, params->>'workDate' work_date from notifications"
                + " where recipient_user_id = ?", an.getId()))
                .containsEntry("link", "/timesheets")
                .containsEntry("work_date", yesterday.toString());
        assertThat(types(binh)).isEmpty();
    }

    @Test
    void runningTwiceOnTheSameDayStillGivesOneNotification() {
        missingOut(an, yesterday);

        assertThat(job.run()).isEqualTo(1);
        assertThat(job.run()).isZero();

        assertThat(types(an)).hasSize(1);
    }

    @Test
    void nobodyMissingCheckoutSendsNothing() {
        completed(an, yesterday);

        assertThat(job.run()).isZero();

        assertThat(count()).isZero();
    }

    @Test
    void todayAndFutureDaysAreNotReminded() {
        missingOut(an, today);
        missingOut(binh, today.plusDays(1));

        assertThat(job.run()).isZero();

        assertThat(types(an)).isEmpty();
        assertThat(types(binh)).isEmpty();
    }

    @Test
    void employeeWithoutActiveAccountIsNotNotified() {
        missingOut(an, yesterday);
        missingOut(binh, yesterday);
        jdbc.update("update users set status = 'LOCKED' where id = ?", binh.getId());

        assertThat(job.run()).isEqualTo(1);

        assertThat(types(an)).containsExactly("MISSING_CHECKOUT");
        assertThat(types(binh)).isEmpty();
    }

    // ===== Hỗ trợ =====

    private void missingOut(User user, LocalDate day) {
        insertDay(user, day, "MISSING_OUT", null);
    }

    private void completed(User user, LocalDate day) {
        insertDay(user, day, "WORK", day.atTime(LocalTime.of(17, 0)));
    }

    private void insertDay(User user, LocalDate day, String status, java.time.LocalDateTime out) {
        jdbc.update("""
                        insert into timesheet_days (employee_id, work_date, office_id, day_type, status,
                            scheduled_start, scheduled_end, first_in, last_out, late_minutes, early_minutes,
                            worked_minutes, paid_units, outside_office, computed_at)
                        values (?, ?, null, 'WORKING_DAY', ?, ?, ?, ?, ?, 0, 0, 0, ?, false, now())
                        """,
                user.getEmployeeId(), day, status, LocalTime.of(8, 0), LocalTime.of(17, 0),
                Timestamp.from(day.atTime(8, 0).atZone(ZONE).toInstant()),
                out == null ? null : Timestamp.from(out.atZone(ZONE).toInstant()),
                new java.math.BigDecimal("MISSING_OUT".equals(status) ? "0" : "1"));
    }

    private List<String> types(User user) {
        return jdbc.queryForList("select type from notifications where recipient_user_id = ? order by id",
                String.class, user.getId());
    }

    private long count() {
        Map<String, Object> row = jdbc.queryForMap("select count(*) c from notifications where recipient_user_id in (?, ?)",
                an.getId(), binh.getId());
        return ((Number) row.get("c")).longValue();
    }
}
