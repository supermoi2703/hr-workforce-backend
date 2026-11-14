package com.hrmworkforce.backend.modules.timesheet;

import com.hrmworkforce.backend.modules.organization.OrgTestData;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestApprovalPeople;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/*
 TimesheetService.recompute trên DB thật. Viết từ đặc tả (TS-12, 36, 39, 40, 61, 64, Q2, Q9) và thiết kế L2 mục 2, 3,
 không từ hành vi của code. Nhân viên An, văn phòng giờ mặc định 8:30-17:30, các ngày thuộc tuần trước (đã qua).
 Dữ liệu ghi đè (quyết định, giải trình, sự cố, sửa công) chèn thẳng bằng SQL vì các bảng này chưa có entity.
 Cả lớp @Transactional (rollback); riêng ca khóa đồng thời chạy ngoài giao dịch của test để hai luồng thấy nhau.
 */
@Transactional
class TimesheetServiceIntegrationTest extends AbstractIntegrationTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    @Autowired
    private TimesheetService service;
    @Autowired
    private TestApprovalPeople people;
    @Autowired
    private OrgTestData org;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private UUID office;
    private UUID an;
    private LocalDate tuesday;

    @BeforeEach
    void setUp() {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        office = org.office("R" + tag.toUpperCase());
        User user = people.person("ts.recompute." + tag + "@test.com", RoleCodes.EMPLOYEE, office);
        an = user.getEmployeeId();
        tuesday = LocalDate.now(ZONE).minusDays(7).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                .plusDays(1);
    }

    @Test
    void ordinaryScanDayIsWrittenAsScan() {
        punch(tuesday, "08:30:00");
        punch(tuesday, "17:30:00");

        service.recompute(an, tuesday);

        Map<String, Object> row = row(tuesday);
        assertThat(row.get("status")).isEqualTo("WORK");
        assertThat((BigDecimal) row.get("paid_units")).isEqualByComparingTo("1");
        assertThat(row.get("paid_units_source")).isEqualTo("SCAN");
        assertThat(row.get("decision_id")).isNull();
        assertThat(row.get("incident_id")).isNull();
        assertThat(row.get("needs_review")).isEqualTo(false);
    }

    @Test
    void missingOutWithoutDecisionWaits() {
        punch(tuesday, "08:40:00");

        service.recompute(an, tuesday);

        Map<String, Object> row = row(tuesday);
        assertThat(row.get("status")).isEqualTo("MISSING_OUT");
        assertThat(row.get("paid_units")).isNull();
        assertThat(row.get("paid_units_source")).isEqualTo("SCAN");
    }

    @Test
    void hrDecisionKeepsMissingOutStatusAndLateMinutes() {
        punch(tuesday, "08:40:00");
        UUID decision = decision(tuesday, "HALF", "0.5", true);

        service.recompute(an, tuesday);

        Map<String, Object> row = row(tuesday);
        assertThat(row.get("status")).isEqualTo("MISSING_OUT");
        assertThat((BigDecimal) row.get("paid_units")).isEqualByComparingTo("0.5");
        assertThat(row.get("paid_units_source")).isEqualTo("HR_DECISION");
        assertThat(row.get("decision_id")).isEqualTo(decision);
        assertThat(row.get("late_minutes")).isEqualTo(10);
    }

    @Test
    void zeroDecisionIsZeroNotWaiting() {
        punch(tuesday, "08:40:00");
        decision(tuesday, "ZERO", "0", true);

        service.recompute(an, tuesday);

        assertThat((BigDecimal) row(tuesday).get("paid_units")).isEqualByComparingTo("0");
    }

    @Test
    void onlyTheCurrentDecisionCounts() {
        punch(tuesday, "08:40:00");
        UUID current = decision(tuesday, "HALF", "0.5", true);
        // Dòng cũ đã bị thay: không được dùng dù là FULL.
        jdbc.update("""
                insert into timesheet_day_decisions (employee_id, work_date, choice, paid_units, reason, is_current,
                                                     superseded_by)
                values (?, ?, 'FULL', 1, 'old', false, ?)""", an, tuesday, current);

        service.recompute(an, tuesday);

        Map<String, Object> row = row(tuesday);
        assertThat((BigDecimal) row.get("paid_units")).isEqualByComparingTo("0.5");
        assertThat(row.get("decision_id")).isEqualTo(current);
    }

    @Test
    void approvedExplanationReplacesTimes() {
        explanation(tuesday, "08:30:00", "17:30:00", "APPROVED");

        service.recompute(an, tuesday);

        Map<String, Object> row = row(tuesday);
        assertThat(row.get("status")).isEqualTo("WORK");
        assertThat((BigDecimal) row.get("paid_units")).isEqualByComparingTo("1");
        assertThat(row.get("paid_units_source")).isEqualTo("EXPLANATION");
    }

    @Test
    void approvedExplanationIsPaidByHoursPresent() {
        // 9:30-17:30: có mặt 7 giờ trên 8 giờ = 0,875, làm tròn gần nhất 0,1 ra 0,9 (TS-64).
        explanation(tuesday, "09:30:00", "17:30:00", "APPROVED");

        service.recompute(an, tuesday);

        assertThat((BigDecimal) row(tuesday).get("paid_units")).isEqualByComparingTo("0.9");
    }

    @Test
    void pendingOrRejectedExplanationIsIgnored() {
        explanation(tuesday, "08:30:00", "17:30:00", "PENDING");

        service.recompute(an, tuesday);

        Map<String, Object> row = row(tuesday);
        assertThat(row.get("status")).isEqualTo("ABSENT");
        assertThat((BigDecimal) row.get("paid_units")).isEqualByComparingTo("0");
        assertThat(row.get("paid_units_source")).isEqualTo("SCAN");
    }

    @Test
    void incidentRescuesAbsentDay() {
        UUID incident = incident("08:00:00", "12:00:00", "ACTIVE");

        service.recompute(an, tuesday);

        Map<String, Object> row = row(tuesday);
        assertThat(row.get("status")).isEqualTo("INCIDENT");
        assertThat((BigDecimal) row.get("paid_units")).isEqualByComparingTo("1");
        assertThat(row.get("paid_units_source")).isEqualTo("INCIDENT");
        assertThat(row.get("incident_id")).isEqualTo(incident);
        assertThat(row.get("needs_review")).isEqualTo(true);
    }

    @Test
    void cancelledIncidentOrOutsideWorkingHoursDoesNothing() {
        incident("08:00:00", "12:00:00", "CANCELLED");
        incident("18:00:00", "20:00:00", "ACTIVE");

        service.recompute(an, tuesday);

        Map<String, Object> row = row(tuesday);
        assertThat(row.get("status")).isEqualTo("ABSENT");
        assertThat(row.get("incident_id")).isNull();
    }

    @Test
    void manualAdjustmentSetsPaidUnits() {
        punch(tuesday, "08:30:00");
        punch(tuesday, "17:30:00");
        UUID adjustment = UUID.randomUUID();
        jdbc.update("""
                insert into timesheet_manual_adjustments (id, employee_id, work_date, new_paid_units, reason)
                values (?, ?, ?, 0.5, 'HR sửa')""", adjustment, an, tuesday);

        service.recompute(an, tuesday);

        Map<String, Object> row = row(tuesday);
        assertThat((BigDecimal) row.get("paid_units")).isEqualByComparingTo("0.5");
        assertThat(row.get("paid_units_source")).isEqualTo("HR_ADJUST");
    }

    @Test
    void holidayStaysZeroEvenWithDecision() {
        jdbc.update("insert into calendar_special_days (office_id, day, kind, name) values (?, ?, 'HOLIDAY', 'Lễ thử')",
                office, tuesday);
        punch(tuesday, "08:40:00");
        decision(tuesday, "FULL", "1", true);

        service.recompute(an, tuesday);

        Map<String, Object> row = row(tuesday);
        assertThat(row.get("status")).isEqualTo("HOLIDAY");
        assertThat((BigDecimal) row.get("paid_units")).isEqualByComparingTo("0");
        assertThat(row.get("paid_units_source")).isEqualTo("SCAN");
        assertThat(row.get("decision_id")).isNull();
        assertThat(row.get("needs_review")).isEqualTo(true);
    }

    @Test
    void recomputeTwiceGivesTheSameRows() {
        LocalDate monday = tuesday.minusDays(1);
        punch(tuesday, "08:40:00");
        UUID decision = decision(tuesday, "FULL", "1", true);
        LocalDate wednesday = tuesday.plusDays(1);
        explanation(wednesday, "08:30:00", "17:30:00", "APPROVED");
        incident("08:00:00", "12:00:00", "ACTIVE");

        service.recompute(an, monday, wednesday.plusDays(1));
        var first = snapshot();
        service.recompute(an, monday, wednesday.plusDays(1));

        assertThat(snapshot()).isEqualTo(first);
        assertThat(first).hasSizeGreaterThanOrEqualTo(4);
        assertThat(row(tuesday).get("decision_id")).isEqualTo(decision);
    }

    @Test
    void recomputeDoesNotWriteTheSourceTables() {
        punch(tuesday, "08:40:00");
        decision(tuesday, "HALF", "0.5", true);
        explanation(tuesday.plusDays(1), "08:30:00", "17:30:00", "APPROVED");
        incident("08:00:00", "12:00:00", "ACTIVE");
        var before = sourceCounts();

        service.recompute(an, tuesday.minusDays(1), tuesday.plusDays(2));

        assertThat(sourceCounts()).isEqualTo(before);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void twoRecomputesOfTheSameEmployeeAreSerializedByTheLock() throws Exception {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            punch(tuesday, "08:40:00");
            CountDownLatch locked = new CountDownLatch(1);
            CountDownLatch bStarted = new CountDownLatch(1);
            // Luồng A giữ khóa, chèn quyết định rồi mới commit sau khi luồng B đã chạy.
            Future<?> a = pool.submit(() -> tx.executeWithoutResult(status -> {
                service.lockEmployee(an);
                locked.countDown();
                await(bStarted);
                sleep(800);
                decision(tuesday, "HALF", "0.5", true);
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            Future<?> b = pool.submit(() -> {
                bStarted.countDown();
                service.recompute(an, tuesday);
            });
            assertThat(bStarted.await(10, TimeUnit.SECONDS)).isTrue();
            sleep(300);
            // A còn giữ khóa nên B phải đang chờ.
            assertThat(b.isDone()).isFalse();

            a.get(20, TimeUnit.SECONDS);
            b.get(20, TimeUnit.SECONDS);

            // B tính sau khi A commit nên thấy quyết định của A.
            Map<String, Object> row = row(tuesday);
            assertThat(row.get("paid_units_source")).isEqualTo("HR_DECISION");
            assertThat((BigDecimal) row.get("paid_units")).isEqualByComparingTo("0.5");
        } finally {
            pool.shutdownNow();
            // Ca này commit thật nên tự dọn phần của mình (nhân viên, văn phòng dùng tên ngẫu nhiên nên để lại).
            jdbc.update("delete from timesheet_days where employee_id = ?", an);
            jdbc.update("delete from timesheet_day_decisions where employee_id = ?", an);
            jdbc.update("delete from attendance_punches where employee_id = ?", an);
        }
    }

    private Map<String, Object> row(LocalDate day) {
        return jdbc.queryForMap("""
                select status, paid_units, paid_units_source, decision_id, incident_id, needs_review, late_minutes
                from timesheet_days where employee_id = ? and work_date = ?""", an, day);
    }

    // Mọi cột kết quả của các dòng của An, trừ dấu thời gian và version, để so sánh hai lần chạy.
    private java.util.List<Map<String, Object>> snapshot() {
        return jdbc.queryForList("""
                select work_date, status, paid_units, paid_units_source, decision_id, incident_id, needs_review,
                       late_minutes, early_minutes, worked_minutes, first_in, last_out
                from timesheet_days where employee_id = ? order by work_date""", an);
    }

    private Map<String, Object> sourceCounts() {
        return jdbc.queryForMap("""
                select (select count(*) from timesheet_day_decisions where employee_id = ?) as decisions,
                       (select count(*) from attendance_explanations where employee_id = ?) as explanations,
                       (select count(*) from timesheet_manual_adjustments where employee_id = ?) as adjustments,
                       (select count(*) from attendance_incidents where office_id = ?) as incidents,
                       (select count(*) from timesheet_change_log where employee_id = ?) as change_log""",
                an, an, an, office, an);
    }

    private UUID decision(LocalDate day, String choice, String units, boolean current) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into timesheet_day_decisions (id, employee_id, work_date, choice, paid_units, reason, is_current)
                values (?, ?, ?, ?, ?, 'HR quyết', ?)""", id, an, day, choice, new BigDecimal(units), current);
        return id;
    }

    private void explanation(LocalDate day, String in, String out, String status) {
        jdbc.update("""
                insert into attendance_explanations (employee_id, work_date, claimed_in, claimed_out, reason, status)
                values (?, ?, ?, ?, 'Giải trình', ?)""", an, day, instant(day, in), instant(day, out), status);
    }

    private UUID incident(String from, String to, String status) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into attendance_incidents (id, office_id, start_at, end_at, reason, status)
                values (?, ?, ?, ?, 'Máy chấm hỏng', ?)""", id, office, instant(tuesday, from), instant(tuesday, to),
                status);
        return id;
    }

    private void punch(LocalDate day, String time) {
        jdbc.update("""
                insert into attendance_punches (employee_id, office_id, work_date, punched_at, source)
                values (?, ?, ?, ?, 'KIOSK')""", an, office, day, instant(day, time));
    }

    private static Timestamp instant(LocalDate day, String time) {
        return Timestamp.from(day.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant());
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
