package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetCalculator.Input;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetCalculator.Result;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

import static org.assertj.core.api.Assertions.assertThat;

// Luật: docs/policies/attendance.md mục 4 (so đến giây, phút làm tròn lên, ở lại muộn không bù, trừ nghỉ trưa)
// và nghỉ có đơn (leave.md mục 3).
class TimesheetCalculatorTest {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final LocalDate DAY = LocalDate.of(2026, 11, 2); // thứ Hai
    private static final LocalDate TODAY = DAY.plusDays(3);
    private static final WorkSchedule NINE_TO_SIX = WorkSchedule.ofStart(DayType.WORKING_DAY, LocalTime.of(9, 0));

    @Test
    void onTimeToTheSecondIsWork() {
        Result r = compute(NINE_TO_SIX, "09:00:00", "18:00:00");
        assertThat(r.status()).isEqualTo(TimesheetStatus.WORK);
        assertThat(r.lateMinutes()).isZero();
        assertThat(r.paidUnits()).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    void oneSecondAfterStartIsOneMinuteLate() {
        Result r = compute(NINE_TO_SIX, "09:00:01", "18:00:00");
        assertThat(r.status()).isEqualTo(TimesheetStatus.LATE);
        assertThat(r.lateMinutes()).isEqualTo(1);
    }

    @Test
    void fractionOfASecondIsNotLate() {
        Instant in = DAY.atTime(9, 0, 0, 500_000_000).atZone(ZONE).toInstant();
        Result r = TimesheetCalculator.compute(new Input(DAY, TODAY, NINE_TO_SIX, in, at("18:00:00"), 2, ZONE));
        assertThat(r.lateMinutes()).isZero();
    }

    @Test
    void stayingLaterDoesNotMakeUpForComingLate() {
        Result r = compute(NINE_TO_SIX, "09:15:00", "19:30:00");
        assertThat(r.status()).isEqualTo(TimesheetStatus.LATE);
        assertThat(r.lateMinutes()).isEqualTo(15);
        assertThat(r.earlyMinutes()).isZero();
    }

    @Test
    void leavingOneSecondEarlyIsEarly() {
        Result r = compute(NINE_TO_SIX, "08:50:00", "17:59:59");
        assertThat(r.status()).isEqualTo(TimesheetStatus.EARLY);
        assertThat(r.earlyMinutes()).isEqualTo(1);
    }

    @Test
    void lateAndEarly() {
        Result r = compute(NINE_TO_SIX, "09:10:30", "17:00:00");
        assertThat(r.status()).isEqualTo(TimesheetStatus.LATE_EARLY);
        assertThat(r.lateMinutes()).isEqualTo(11);
        assertThat(r.earlyMinutes()).isEqualTo(60);
    }

    @Test
    void workedMinutesExcludeLunch() {
        assertThat(compute(NINE_TO_SIX, "11:00:00", "15:00:00").workedMinutes()).isEqualTo(180);
        assertThat(compute(NINE_TO_SIX, "09:00:00", "18:00:00").workedMinutes()).isEqualTo(480);
        assertThat(compute(NINE_TO_SIX, "12:30:00", "18:00:00").workedMinutes()).isEqualTo(300);
    }

    @Test
    void onePunchOnAPastDayIsMissingOutAndStillCountsLate() {
        Result r = TimesheetCalculator.compute(new Input(DAY, TODAY, NINE_TO_SIX, at("09:05:00"), at("09:05:00"), 1, ZONE));
        assertThat(r.status()).isEqualTo(TimesheetStatus.MISSING_OUT);
        assertThat(r.lateMinutes()).isEqualTo(5);
        assertThat(r.paidUnits()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void onePunchTodayIsInProgress() {
        Result r = TimesheetCalculator.compute(new Input(DAY, DAY, NINE_TO_SIX, at("08:55:00"), at("08:55:00"), 1, ZONE));
        assertThat(r.status()).isEqualTo(TimesheetStatus.IN_PROGRESS);
    }

    @Test
    void noPunchIsAbsentInThePastAndUpcomingOtherwise() {
        assertThat(TimesheetCalculator.compute(new Input(DAY, TODAY, NINE_TO_SIX, null, null, 0, ZONE)).status())
                .isEqualTo(TimesheetStatus.ABSENT);
        assertThat(TimesheetCalculator.compute(new Input(DAY, DAY, NINE_TO_SIX, null, null, 0, ZONE)).status())
                .isEqualTo(TimesheetStatus.UPCOMING);
    }

    @Test
    void holidayIsPaidEvenWithoutPunches() {
        WorkSchedule holiday = WorkSchedule.ofStart(DayType.HOLIDAY, LocalTime.of(8, 30));
        Result r = TimesheetCalculator.compute(new Input(DAY, TODAY, holiday, null, null, 0, ZONE));
        assertThat(r.status()).isEqualTo(TimesheetStatus.HOLIDAY);
        assertThat(r.paidUnits()).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    void weeklyOffIsNotPaid() {
        WorkSchedule off = WorkSchedule.ofStart(DayType.WEEKLY_OFF, LocalTime.of(8, 30));
        Result r = compute(off, "09:00:00", "12:00:00");
        assertThat(r.status()).isEqualTo(TimesheetStatus.OFF);
        assertThat(r.paidUnits()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void scheduleFromStartTimeHasFixedLunchAndNineHourSpan() {
        WorkSchedule s = WorkSchedule.ofStart(DayType.WORKING_DAY, LocalTime.of(7, 30));
        assertThat(s.morningEnd()).isEqualTo(LocalTime.NOON);
        assertThat(s.afternoonStart()).isEqualTo(LocalTime.of(13, 0));
        assertThat(s.afternoonEnd()).isEqualTo(LocalTime.of(16, 30));
    }

    // ===== Đơn nghỉ đã duyệt (leave.md mục 3, attendance.md mục 4) =====

    @Test
    void approvedFullDayLeaveIsPaidLeaveWithoutPunches() {
        Result r = withLeave(null, null, 0, leave(true, true, "1"));
        assertThat(r.status()).isEqualTo(TimesheetStatus.LEAVE_PAID);
        assertThat(r.paidUnits()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(r.expectedStart()).isNull();
    }

    @Test
    void unpaidFullDayLeaveIsNotPaid() {
        Result r = withLeave(null, null, 0, leave(true, true, "0"));
        assertThat(r.status()).isEqualTo(TimesheetStatus.LEAVE_UNPAID);
        assertThat(r.paidUnits()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void morningLeaveMeansTheDayStartsAtOnePm() {
        // Nghỉ sáng có lương, chiều vào 12:58, ra 18:00: không muộn, đủ 1 công.
        Result r = withLeave("12:58:00", "18:00:00", 2, leave(true, false, "0.5"));
        assertThat(r.status()).isEqualTo(TimesheetStatus.WORK);
        assertThat(r.expectedStart()).isEqualTo(LocalTime.of(13, 0));
        assertThat(r.expectedEnd()).isEqualTo(LocalTime.of(18, 0));
        assertThat(r.paidUnits()).isEqualByComparingTo(BigDecimal.ONE);

        Result late = withLeave("13:00:01", "18:00:00", 2, leave(true, false, "0.5"));
        assertThat(late.status()).isEqualTo(TimesheetStatus.LATE);
        assertThat(late.lateMinutes()).isEqualTo(1);
    }

    @Test
    void afternoonLeaveMeansTheDayEndsAtNoon() {
        Result r = withLeave("09:00:00", "12:00:00", 2, leave(false, true, "0.5"));
        assertThat(r.status()).isEqualTo(TimesheetStatus.WORK);
        assertThat(r.expectedEnd()).isEqualTo(LocalTime.NOON);
        assertThat(r.paidUnits()).isEqualByComparingTo(BigDecimal.ONE);

        Result early = withLeave("09:00:00", "11:30:00", 2, leave(false, true, "0.5"));
        assertThat(early.status()).isEqualTo(TimesheetStatus.EARLY);
        assertThat(early.earlyMinutes()).isEqualTo(30);
    }

    @Test
    void unpaidHalfDayLeavePaysOnlyTheWorkedHalf() {
        Result r = withLeave("13:00:00", "18:00:00", 2, leave(true, false, "0"));
        assertThat(r.paidUnits()).isEqualByComparingTo("0.5");
    }

    @Test
    void halfDayLeaveWithoutPunchesOnAPastDayIsAbsentForTheOtherHalf() {
        Result r = withLeave(null, null, 0, leave(true, false, "0.5"));
        assertThat(r.status()).isEqualTo(TimesheetStatus.ABSENT);
        assertThat(r.paidUnits()).isEqualByComparingTo("0.5");
    }

    @Test
    void holidayWinsOverLeave() {
        WorkSchedule holiday = WorkSchedule.ofStart(DayType.HOLIDAY, LocalTime.of(8, 30));
        Result r = TimesheetCalculator.compute(new Input(DAY, TODAY, holiday, null, null, 0, ZONE,
                leave(true, true, "1")));
        assertThat(r.status()).isEqualTo(TimesheetStatus.HOLIDAY);
    }

    @Test
    void wfhWithInAndOutIsRemoteAndOneUnit() {
        Result r = remote("08:59:00", "18:00:00", 2, null, LeavePart.FULL_DAY, DAY);
        assertThat(r.status()).isEqualTo(TimesheetStatus.REMOTE);
        assertThat(r.paidUnits()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(r.lateMinutes()).isZero();
    }

    @Test
    void wfhStillNeedsToBeOnTime() {
        Result r = remote("09:10:00", "17:30:00", 2, null, LeavePart.FULL_DAY, DAY);
        assertThat(r.status()).isEqualTo(TimesheetStatus.REMOTE);
        assertThat(r.lateMinutes()).isEqualTo(10);
        assertThat(r.earlyMinutes()).isEqualTo(30);
    }

    @Test
    void wfhWithOnePunchIsMissingOut() {
        Result r = remote("09:00:00", "09:00:00", 1, null, LeavePart.FULL_DAY, DAY);
        assertThat(r.status()).isEqualTo(TimesheetStatus.MISSING_OUT);
        assertThat(r.paidUnits()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void wfhWithoutPunchIsAbsentOnceTheDayIsOver() {
        Result r = remote(null, null, 0, null, LeavePart.FULL_DAY, DAY);
        assertThat(r.status()).isEqualTo(TimesheetStatus.ABSENT);
        assertThat(r.paidUnits()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    @Test
    void wfhPunchesTooCloseCountAsMissingOut() {
        // Khung 9 tiếng, phải cách nhau ít nhất 4 giờ 30.
        assertThat(remote("09:00:00", "13:29:59", 2, null, LeavePart.FULL_DAY, DAY).status())
                .isEqualTo(TimesheetStatus.MISSING_OUT);
        assertThat(remote("09:00:00", "13:30:00", 2, null, LeavePart.FULL_DAY, DAY).status())
                .isEqualTo(TimesheetStatus.REMOTE);
    }

    @Test
    void wfhPunchesTooCloseTodayAreStillInProgress() {
        assertThat(remote("09:00:00", "09:30:00", 2, null, LeavePart.FULL_DAY, DAY).status())
                .isEqualTo(TimesheetStatus.MISSING_OUT);
        Result r = TimesheetCalculator.compute(new Input(DAY, DAY, NINE_TO_SIX, at("09:00:00"), at("09:30:00"), 2, ZONE,
                null, LeavePart.FULL_DAY, true, 50));
        assertThat(r.status()).isEqualTo(TimesheetStatus.IN_PROGRESS);
    }

    @Test
    void halfDayWfhOnAnOfficeDayNeedsOneInAndOneOutForTheWholeDay() {
        Result r = remote("08:55:00", "18:05:00", 2, null, LeavePart.MORNING, DAY);
        assertThat(r.status()).isEqualTo(TimesheetStatus.REMOTE);
        assertThat(r.paidUnits()).isEqualByComparingTo(BigDecimal.ONE);
        assertThat(r.expectedStart()).isEqualTo(LocalTime.of(9, 0));
        assertThat(r.expectedEnd()).isEqualTo(LocalTime.of(18, 0));
    }

    @Test
    void halfDayWfhWithHalfDayLeaveUsesTheWfhPartOnly() {
        Result r = remote("08:55:00", "12:05:00", 2, leave(false, true, "0.5"), LeavePart.MORNING, DAY);
        assertThat(r.status()).isEqualTo(TimesheetStatus.REMOTE);
        assertThat(r.expectedEnd()).isEqualTo(LocalTime.of(12, 0));
        assertThat(r.paidUnits()).isEqualByComparingTo(BigDecimal.ONE);
    }

    @Test
    void fullDayLeaveWinsOverWfh() {
        Result r = remote(null, null, 0, leave(true, true, "1"), LeavePart.FULL_DAY, DAY);
        assertThat(r.status()).isEqualTo(TimesheetStatus.LEAVE_PAID);
    }

    @Test
    void wfhDoesNotNeedPunchesWhenThePolicyIsOff() {
        Result past = TimesheetCalculator.compute(new Input(DAY, TODAY, NINE_TO_SIX, null, null, 0, ZONE, null,
                LeavePart.FULL_DAY, false, 50));
        assertThat(past.status()).isEqualTo(TimesheetStatus.REMOTE);
        assertThat(past.paidUnits()).isEqualByComparingTo(BigDecimal.ONE);
        Result future = TimesheetCalculator.compute(new Input(TODAY.plusDays(3), TODAY, NINE_TO_SIX, null, null, 0, ZONE,
                null, LeavePart.FULL_DAY, false, 50));
        assertThat(future.status()).isEqualTo(TimesheetStatus.UPCOMING);
    }

    private static Result withLeave(String in, String out, long count, LeaveDay leave) {
        return TimesheetCalculator.compute(new Input(DAY, TODAY, NINE_TO_SIX, in == null ? null : at(in),
                out == null ? null : at(out), count, ZONE, leave));
    }

    private static Result remote(String in, String out, long count, LeaveDay leave, LeavePart part, LocalDate day) {
        return TimesheetCalculator.compute(new Input(day, TODAY, NINE_TO_SIX, in == null ? null : at(in),
                out == null ? null : at(out), count, ZONE, leave, part, true, 50));
    }

    private static LeaveDay leave(boolean morning, boolean afternoon, String paidUnits) {
        return new LeaveDay(DAY, morning, afternoon, new BigDecimal(paidUnits), "ANNUAL");
    }

    private static Result compute(WorkSchedule schedule, String in, String out) {
        return TimesheetCalculator.compute(new Input(DAY, TODAY, schedule, at(in), at(out), 2, ZONE));
    }

    private static Instant at(String time) {
        return DAY.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant();
    }
}
