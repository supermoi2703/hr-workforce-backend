package com.hrmworkforce.backend.modules.dashboard.service;

import com.hrmworkforce.backend.modules.dashboard.service.UtilizationCalculator.PersonLoad;
import com.hrmworkforce.backend.modules.project.dto.AllocationView;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.enums.WorkloadZone;
import com.hrmworkforce.backend.modules.project.enums.ZoneReason;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.LoadAssessment;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.WorkloadWeek;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

// Utilization theo kế hoạch và luật quá tải (README module dashboard mục 3). Mốc: thứ Hai 7/12/2026, hai tuần làm việc.
class UtilizationCalculatorTest {

    private static final LocalDate MON = LocalDate.of(2026, 12, 7);
    private static final UUID CRM = UUID.randomUUID();
    private static final UUID HRM = UUID.randomUUID();
    private static final List<LocalDate> WEEKS = List.of(MON, MON.plusWeeks(1));

    /** Thứ Hai tới thứ Sáu của hai tuần. */
    private static List<LocalDate> workingDays() {
        List<LocalDate> days = new ArrayList<>();
        for (int week = 0; week < 2; week++) {
            for (int day = 0; day < 5; day++) {
                days.add(MON.plusWeeks(week).plusDays(day));
            }
        }
        return days;
    }

    private static AllocationView row(UUID project, int percent, LocalDate from, LocalDate to) {
        return new AllocationView(project, "P", UUID.randomUUID(), ProjectRole.MEMBER, percent, from, to);
    }

    @Test
    void nobodyAllocatedIsBench() {
        PersonLoad load = UtilizationCalculator.of(workingDays(), List.of(), Set.of(), WEEKS, 100);

        assertThat(load.plannedPercent()).isZero();
        assertThat(load.allocated()).isFalse();
        assertThat(load.weeks()).containsExactly(0, 0);
        assertThat(load.weeksAllocated()).containsExactly(false, false);
    }

    @Test
    void plannedIsTheAverageOverWorkingDaysAndBillableIsItsShare() {
        // CRM (tính phí) 50% cả hai tuần, HRM 40% chỉ tuần đầu
        List<AllocationView> rows = List.of(row(CRM, 50, MON.minusDays(30), null),
                row(HRM, 40, MON, MON.plusDays(4)));

        PersonLoad load = UtilizationCalculator.of(workingDays(), rows, Set.of(CRM), WEEKS, 100);

        assertThat(load.plannedPercent()).isEqualTo(70);
        assertThat(load.billablePercent()).isEqualTo(50);
        assertThat(load.maxDailyPercent()).isEqualTo(90);
        assertThat(load.firstOverDay()).isNull();
        assertThat(load.weeks()).containsExactly(90, 50);
        assertThat(load.allocated()).isTrue();
    }

    @Test
    void weekendAllocationDoesNotCountAndAWeekWithoutWorkingDaysIsEmpty() {
        List<LocalDate> firstWeekOnly = workingDays().subList(0, 5);
        List<AllocationView> rows = List.of(row(CRM, 100, MON.plusDays(5), MON.plusDays(6)));

        PersonLoad load = UtilizationCalculator.of(firstWeekOnly, rows, Set.of(), WEEKS, 100);

        assertThat(load.plannedPercent()).isZero();
        assertThat(load.allocated()).isFalse();
        assertThat(load.weeks()).containsExactly(0, null);
    }

    @Test
    void theFirstWorkingDayOverTheLimitIsReported() {
        List<AllocationView> rows = List.of(row(CRM, 60, MON, null), row(HRM, 50, MON.plusDays(2), MON.plusDays(3)));

        PersonLoad load = UtilizationCalculator.of(workingDays(), rows, Set.of(), WEEKS, 100);

        assertThat(load.firstOverDay()).isEqualTo(MON.plusDays(2));
        assertThat(load.maxDailyPercent()).isEqualTo(110);
        // Trần cao hơn thì không vượt
        assertThat(UtilizationCalculator.of(workingDays(), rows, Set.of(), WEEKS, 120).firstOverDay()).isNull();
    }

    @Test
    void redIsOverloadedAndYellowNeedsAgreement() {
        WorkloadWeek fine = new WorkloadWeek(MON, 2400, 2000, 0, 83, WorkloadZone.GREEN);
        WorkloadWeek busy = new WorkloadWeek(MON.plusWeeks(1), 2400, 2880, 0, 120, WorkloadZone.YELLOW);
        LoadAssessment yellow = new LoadAssessment(WorkloadZone.YELLOW, List.of(ZoneReason.WEEK_OVER_CAPACITY),
                List.of(fine, busy), busy, null, Map.of());
        LoadAssessment red = new LoadAssessment(WorkloadZone.RED,
                List.of(ZoneReason.WEEK_OVER_CAPACITY, ZoneReason.DAY_OVER_MAX), List.of(fine, busy), busy,
                MON.plusWeeks(1).plusDays(2), Map.of());

        assertThat(OverloadRule.overloaded(yellow)).isFalse();
        assertThat(OverloadRule.needsAgreement(yellow)).isTrue();
        assertThat(OverloadRule.overloaded(red)).isTrue();
        assertThat(OverloadRule.overWeeks(red)).containsExactly(busy);
        // Ngày quá trần giờ được báo trước; không có thì thứ Hai của tuần đầu tiên không xanh
        assertThat(OverloadRule.firstOverDay(red)).isEqualTo(MON.plusWeeks(1).plusDays(2));
        assertThat(OverloadRule.firstOverDay(yellow)).isEqualTo(MON.plusWeeks(1));
    }

    @Test
    void projectSharesAreAverageTimeOverWorkingDays() {
        // CRM 50% cả hai tuần, HRM 40% chỉ tuần đầu → CRM 0,5 FTE, HRM 0,2 FTE
        List<AllocationView> rows = List.of(row(CRM, 50, MON.minusDays(30), null), row(HRM, 40, MON, MON.plusDays(4)));

        assertThat(UtilizationCalculator.projectShares(workingDays(), rows))
                .containsEntry(CRM, 0.5).containsEntry(HRM, 0.2).hasSize(2);
        assertThat(UtilizationCalculator.projectShares(List.of(), rows)).isEmpty();
    }

    @Test
    void bucketsSplitTheDistribution() {
        assertThat(List.of(0, 1, 50, 51, 80, 81, 100, 101).stream().map(UtilizationCalculator::bucket))
                .containsExactly("0", "1-50", "1-50", "51-80", "51-80", "81-100", "81-100", "over-100");
        assertThat(UtilizationCalculator.average(7, 2)).isEqualTo(4);
        assertThat(UtilizationCalculator.average(5, 0)).isZero();
    }

    @Test
    void actualPeriodIsTheFourFullWeeksBeforeThisWeek() {
        UtilizationCalculator.Period expected = new UtilizationCalculator.Period(LocalDate.of(2026, 11, 9),
                LocalDate.of(2026, 12, 6));
        // Thứ Hai, giữa tuần, Chủ nhật của cùng tuần: cùng một kỳ
        assertThat(UtilizationCalculator.actualPeriod(LocalDate.of(2026, 12, 7))).isEqualTo(expected);
        assertThat(UtilizationCalculator.actualPeriod(LocalDate.of(2026, 12, 10))).isEqualTo(expected);
        assertThat(UtilizationCalculator.actualPeriod(LocalDate.of(2026, 12, 13))).isEqualTo(expected);
        assertThat(UtilizationCalculator.actualPeriod(LocalDate.of(2026, 12, 14)).from())
                .isEqualTo(LocalDate.of(2026, 11, 16));
    }

    @Test
    void actualPercentIsLoggedOverCapacityAndMayPassOneHundred() {
        assertThat(UtilizationCalculator.actualPercent(9600, 9600)).isEqualTo(100);
        assertThat(UtilizationCalculator.actualPercent(1000, 3000)).isEqualTo(33);
        assertThat(UtilizationCalculator.actualPercent(4800, 3840)).isEqualTo(125);
        assertThat(UtilizationCalculator.actualPercent(480, 0)).isZero();
    }
}
