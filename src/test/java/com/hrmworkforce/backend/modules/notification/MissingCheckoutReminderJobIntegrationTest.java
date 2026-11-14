package com.hrmworkforce.backend.modules.notification;

import com.hrmworkforce.backend.modules.notification.job.MissingCheckoutReminderJob;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetQueryService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.AopTestUtils;
import org.springframework.test.util.ReflectionTestUtils;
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
 Job nhắc quên check-out. Viết từ yêu cầu: mỗi sáng nhắc những người thiếu giờ ra trong 7 ngày gần nhất tính từ hôm qua
 (sáng thứ Hai vẫn nhắc thứ Sáu), mỗi người một lần cho mỗi ngày dù chạy nhiều lần, ngày cũ hơn 7 ngày, hôm nay và tương lai
 không nhắc, người không còn tài khoản hoạt động thì không nhận.
 Đồng hồ cố định ở sáng thứ Hai 16/11/2026 08:00 (đặt cho cả job và TimesheetQueryService) để không lệch nửa đêm.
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
    @Autowired
    private TimesheetQueryService timesheetQueryService;

    private User an;
    private User binh;
    private LocalDate today;
    private LocalDate yesterday;
    private Clock originalClock;

    @BeforeEach
    void setUp() {
        originalClock = clock;
        Clock monday = Clock.fixed(LocalDate.of(2026, 11, 16).atTime(8, 0).atZone(ZONE).toInstant(), ZONE);
        ReflectionTestUtils.setField(job, "clock", monday);
        // Gán vào Object trước: hàm generic dễ bị chọn nhầm bản setField nhận Class
        Object queryTarget = AopTestUtils.getUltimateTargetObject(timesheetQueryService);
        ReflectionTestUtils.setField(queryTarget, "clock", monday);
        clock = monday;
        UUID office = UUID.randomUUID();
        an = people.person("mco.an@test.com", RoleCodes.EMPLOYEE, office);
        binh = people.person("mco.binh@test.com", RoleCodes.EMPLOYEE, office);
        today = LocalDate.now(clock.withZone(ZONE));
        yesterday = today.minusDays(1);
    }

    @AfterEach
    void restoreClock() {
        ReflectionTestUtils.setField(job, "clock", originalClock);
        Object queryTarget = AopTestUtils.getUltimateTargetObject(timesheetQueryService);
        ReflectionTestUtils.setField(queryTarget, "clock", originalClock);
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
    void mondayMorningRemindsFridayAndSaturdayGapsNotJustYesterday() {
        LocalDate friday = today.minusDays(3);
        missingOut(an, friday);

        assertThat(job.run()).isEqualTo(1);

        assertThat(jdbc.queryForList("select params->>'workDate' from notifications where recipient_user_id = ?",
                String.class, an.getId())).containsExactly(friday.toString());
    }

    @Test
    void gapSevenDaysAgoIsRemindedButEightDaysAgoIsNot() {
        missingOut(an, today.minusDays(7));
        missingOut(binh, today.minusDays(8));

        assertThat(job.run()).isEqualTo(1);

        assertThat(types(an)).containsExactly("MISSING_CHECKOUT");
        assertThat(types(binh)).isEmpty();
    }

    @Test
    void runningTwiceInARowDoesNotAddNotifications() {
        missingOut(an, yesterday);
        missingOut(an, today.minusDays(4));
        missingOut(binh, today.minusDays(6));

        assertThat(job.run()).isEqualTo(3);
        long before = count();
        assertThat(job.run()).isZero();

        assertThat(count()).isEqualTo(before);
    }

    @Test
    void twoDifferentMissingDaysOfOnePersonGiveTwoNotificationsEachWithItsOwnWorkDate() {
        LocalDate older = today.minusDays(4);
        missingOut(an, yesterday);
        missingOut(an, older);

        assertThat(job.run()).isEqualTo(2);

        assertThat(jdbc.queryForList("select params->>'workDate' from notifications where recipient_user_id = ?",
                String.class, an.getId())).containsExactlyInAnyOrder(yesterday.toString(), older.toString());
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
                "MISSING_OUT".equals(status) || "IN_PROGRESS".equals(status) ? null : new java.math.BigDecimal("1"));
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
