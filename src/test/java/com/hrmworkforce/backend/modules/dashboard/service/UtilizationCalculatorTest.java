package com.hrmworkforce.backend.modules.dashboard.service;

import com.hrmworkforce.backend.modules.dashboard.service.UtilizationCalculator.PersonLoad;
import com.hrmworkforce.backend.modules.project.dto.AllocationView;
import com.hrmworkforce.backend.modules.project.dto.WeekLoad;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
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
        assertThat(OverloadRule.overAllocated(load)).isTrue();
        // Trần cao hơn thì không vượt
        assertThat(UtilizationCalculator.of(workingDays(), rows, Set.of(), WEEKS, 120).firstOverDay()).isNull();
    }

    @Test
    void moreOpenWorkThanCapacityInAWeekIsOverloadedEvenUnderTheLimit() {
        PersonLoad load = UtilizationCalculator.of(workingDays(), List.of(row(CRM, 50, MON, null)), Set.of(),
                WEEKS, 100);
        List<WeekLoad> weeks = List.of(new WeekLoad(MON, 2400, 2000), new WeekLoad(MON.plusWeeks(1), 1920, 2100));

        assertThat(OverloadRule.overCapacityWeeks(weeks)).extracting(WeekLoad::weekStart)
                .containsExactly(MON.plusWeeks(1));
        assertThat(OverloadRule.overloaded(load, weeks)).isTrue();
        assertThat(OverloadRule.overloaded(load, weeks.subList(0, 1))).isFalse();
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
}
