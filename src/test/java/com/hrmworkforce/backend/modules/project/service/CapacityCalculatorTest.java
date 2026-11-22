package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.project.enums.CapacityFlag;
import com.hrmworkforce.backend.modules.project.enums.RiskCode;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

// Công thức năng lực, tải, rủi ro ở đặc tả mục 6. Tuần mẫu: thứ Hai 09/11/2026 tới thứ Sáu 13/11.
class CapacityCalculatorTest {

    private static final LocalDate MON = LocalDate.of(2026, 11, 9);
    private static final LocalDate FRI = MON.plusDays(4);

    private static Set<LocalDate> weekdays() {
        return IntStream.range(0, 5).mapToObj(MON::plusDays).collect(Collectors.toSet());
    }

    private static LeaveDay full(LocalDate day) {
        return new LeaveDay(day, true, true, BigDecimal.ONE, "ANNUAL");
    }

    private static LeaveDay morning(LocalDate day) {
        return new LeaveDay(day, true, false, new BigDecimal("0.5"), "ANNUAL");
    }

    @Test
    void fullWeekIsFortyHours() {
        assertThat(CapacityCalculator.personDays(weekdays(), Map.of()).capacity(MON, FRI)).isEqualTo(2400);
    }

    @Test
    void taskHoursPerDayAndExtraMinutesShapeTheCapacity() {
        LocalDate thursday = MON.plusDays(3);
        // 6 giờ một ngày; nghỉ sáng thứ Năm còn 3 giờ; thứ Sáu cộng thêm 2 giờ (chỗ cắm OT)
        PersonDays days = CapacityCalculator.personDays(weekdays(), Map.of(thursday, morning(thursday)), 360,
                Map.of(FRI, 120, FRI.plusDays(1), 120));

        assertThat(days.minutes()).containsEntry(thursday, 180).containsEntry(FRI, 480);
        assertThat(days.capacity(MON, FRI.plusDays(1))).isEqualTo(3 * 360 + 180 + 480); // thứ Bảy không phải ngày làm
    }

    @Test
    void projectShareCountsOnlyTheAllocatedPercentOfEachDay() {
        LocalDate thursday = MON.plusDays(3);
        PersonDays days = CapacityCalculator.personDays(weekdays(), Map.of(thursday, full(thursday)));

        // 50% tới thứ Tư, 100% từ thứ Năm; thứ Năm nghỉ cả ngày
        int share = CapacityCalculator.projectShare(days, MON, FRI, day -> day.isBefore(thursday) ? 50 : 100);

        assertThat(share).isEqualTo(3 * 240 + 480);
        assertThat(CapacityCalculator.projectShare(days, MON, FRI, day -> 0)).isZero();
    }

    @Test
    void holidayAndFullDayLeaveAreRemoved() {
        Set<LocalDate> working = weekdays();
        working.remove(MON.plusDays(1));
        LocalDate thursday = MON.plusDays(3);
        PersonDays days = CapacityCalculator.personDays(working, Map.of(thursday, full(thursday)));
        assertThat(days.capacity(MON, FRI)).isEqualTo(1440);
    }

    @Test
    void halfDayLeaveRemovesFourHours() {
        PersonDays days = CapacityCalculator.personDays(weekdays(), Map.of(MON, morning(MON)));
        assertThat(days.capacity(MON, FRI)).isEqualTo(2160);
        assertThat(days.fullLeaveDays()).isEmpty();
        assertThat(days.leaveBetween(MON, FRI)).containsExactly(MON);
    }

    @Test
    void leaveOnWeekendIsIgnored() {
        LocalDate saturday = MON.plusDays(5);
        PersonDays days = CapacityCalculator.personDays(weekdays(), Map.of(saturday, full(saturday)));
        assertThat(days.leaveBetween(MON, saturday)).isEmpty();
    }

    @Test
    void overdueTaskCountsInCurrentWeek() {
        assertThat(CapacityCalculator.countsInWeek(MON.minusDays(10), MON.plusDays(1), MON)).isTrue();
        assertThat(CapacityCalculator.countsInWeek(MON.plusDays(8), MON, MON)).isFalse();
        assertThat(CapacityCalculator.countsInWeek(null, MON, MON)).isFalse();
    }

    @Test
    void flagsFollowTheThresholds() {
        assertThat(CapacityCalculator.flags(1920, 2160, 1)).containsExactly(CapacityFlag.OVERLOADED, CapacityFlag.ON_LEAVE);
        assertThat(CapacityCalculator.flags(2400, 100, 0)).containsExactly(CapacityFlag.IDLE);
        assertThat(CapacityCalculator.flags(2400, 1000, 0)).isEmpty();
    }

    @Test
    void dueOnFullDayLeaveIsHighRisk() {
        LocalDate thursday = MON.plusDays(3);
        PersonDays days = CapacityCalculator.personDays(weekdays(), Map.of(thursday, full(thursday)));
        var codes = CapacityCalculator.risks(MON, thursday, 60, false, days);
        assertThat(codes).containsExactly(RiskCode.DUE_ON_LEAVE);
        assertThat(CapacityCalculator.isHigh(codes)).isTrue();
    }

    @Test
    void leaveBeforeDueIsMediumRisk() {
        LocalDate tuesday = MON.plusDays(1);
        PersonDays days = CapacityCalculator.personDays(weekdays(), Map.of(tuesday, full(tuesday)));
        var codes = CapacityCalculator.risks(MON, FRI, 60, false, days);
        assertThat(codes).containsExactly(RiskCode.LEAVE_BEFORE_DUE);
        assertThat(CapacityCalculator.isHigh(codes)).isFalse();
    }

    @Test
    void notEnoughTimeUntilDue() {
        PersonDays days = CapacityCalculator.personDays(weekdays(), Map.of());
        assertThat(CapacityCalculator.risks(MON, MON.plusDays(1), 2000, false, days)).containsExactly(RiskCode.NOT_ENOUGH_TIME);
    }

    @Test
    void overdueAndBlocked() {
        PersonDays days = CapacityCalculator.personDays(weekdays(), Map.of());
        assertThat(CapacityCalculator.risks(FRI, MON, 60, true, days)).containsExactly(RiskCode.OVERDUE, RiskCode.BLOCKED);
        assertThat(CapacityCalculator.risks(MON, null, 60, true, days)).containsExactly(RiskCode.BLOCKED);
    }
}
