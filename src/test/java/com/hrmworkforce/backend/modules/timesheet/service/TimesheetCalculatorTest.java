package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.calendar.enums.DayType;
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

// Luật: docs/policies/attendance.md mục 4 (so đến giây, phút làm tròn lên, ở lại muộn không bù, trừ nghỉ trưa).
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

    private static Result compute(WorkSchedule schedule, String in, String out) {
        return TimesheetCalculator.compute(new Input(DAY, TODAY, schedule, at(in), at(out), 2, ZONE));
    }

    private static Instant at(String time) {
        return DAY.atTime(LocalTime.parse(time)).atZone(ZONE).toInstant();
    }
}
