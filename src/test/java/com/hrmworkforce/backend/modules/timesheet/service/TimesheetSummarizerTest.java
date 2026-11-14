package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.TimesheetDayResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.TimesheetSummary;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

// Q3: công null (chờ HR quyết) không cộng. Q4: nghỉ / WFH nửa ngày đếm 0,5 trong tổng hợp.
class TimesheetSummarizerTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 2);

    @Test
    void nullPaidUnitsIsSkippedNotCounted() {
        TimesheetSummary s = TimesheetSummarizer.summarize(List.of(
                day(TimesheetStatus.WORK, "1", null, null),
                day(TimesheetStatus.MISSING_OUT, null, null, null),
                day(TimesheetStatus.WORK, "0.9", null, null)));
        assertThat(s.paidUnits()).isEqualByComparingTo("1.9");
    }

    @Test
    void allDaysPendingGivesZeroTotal() {
        TimesheetSummary s = TimesheetSummarizer.summarize(List.of(
                day(TimesheetStatus.MISSING_OUT, null, null, null),
                day(TimesheetStatus.IN_PROGRESS, null, null, null)));
        assertThat(s.paidUnits()).isEqualByComparingTo(BigDecimal.ZERO);
    }

    // TQ-35: chỉ ngày MISSING_OUT còn chờ (công null) mới đếm là thiếu giờ ra; ngày HR đã quyết (công 0,5) thì không.
    @Test
    void onlyPendingMissingOutDaysAreCounted() {
        TimesheetSummary s = TimesheetSummarizer.summarize(List.of(
                day(TimesheetStatus.MISSING_OUT, null, null, null),
                day(TimesheetStatus.MISSING_OUT, "0.5", null, null)));
        assertThat(s.missingOutCount()).isEqualTo(1);
        assertThat(s.paidUnits()).isEqualByComparingTo("0.5");
    }

    @Test
    void halfDayLeaveAndHalfDayWfhCountAsHalf() {
        TimesheetSummary s = TimesheetSummarizer.summarize(List.of(
                day(TimesheetStatus.WORK, "1", LeavePart.AFTERNOON, null),
                day(TimesheetStatus.LEAVE_PAID, "1", LeavePart.FULL_DAY, null),
                day(TimesheetStatus.REMOTE, "1", null, LeavePart.MORNING),
                day(TimesheetStatus.REMOTE, "1", null, LeavePart.FULL_DAY)));
        assertThat(s.leaveDays()).isEqualByComparingTo("1.5");
        assertThat(s.remoteDays()).isEqualByComparingTo("1.5");
        assertThat(s.paidUnits()).isEqualByComparingTo("4");
    }

    @Test
    void manyDaysAddUpCountsAndMinutes() {
        TimesheetSummary s = TimesheetSummarizer.summarize(List.of(
                dayWith(TimesheetStatus.LATE, "0.9", 30, 0),
                dayWith(TimesheetStatus.LATE_EARLY, "0.8", 10, 20),
                dayWith(TimesheetStatus.EARLY, "0.9", 0, 25),
                dayWith(TimesheetStatus.ABSENT, "0", 0, 0),
                dayWith(TimesheetStatus.MISSING_OUT, null, 5, 0),
                dayWith(TimesheetStatus.WORK, "1", 0, 0)));
        assertThat(s.paidUnits()).isEqualByComparingTo("3.6");
        assertThat(s.lateCount()).isEqualTo(3);
        assertThat(s.lateMinutes()).isEqualTo(45);
        assertThat(s.earlyCount()).isEqualTo(2);
        assertThat(s.earlyMinutes()).isEqualTo(45);
        assertThat(s.absentCount()).isEqualTo(1);
        assertThat(s.missingOutCount()).isEqualTo(1);
    }

    private static TimesheetDayResponse day(TimesheetStatus status, String paid, LeavePart leave, LeavePart remote) {
        return new TimesheetDayResponse(DAY, DayType.WORKING_DAY, status, null, null, null, null, null, 0, 0, 0,
                paid == null ? null : new BigDecimal(paid), leave, null, remote, false);
    }

    private static TimesheetDayResponse dayWith(TimesheetStatus status, String paid, int late, int early) {
        return new TimesheetDayResponse(DAY, DayType.WORKING_DAY, status, null, null, null, null, null, late, early,
                0, paid == null ? null : new BigDecimal(paid), null, null, null, false);
    }
}
