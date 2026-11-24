package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.project.enums.WorkloadZone;
import com.hrmworkforce.backend.modules.project.enums.ZoneReason;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.LoadAssessment;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.LoadItem;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.Spread;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.Thresholds;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/*
 Tính tải theo task (README module project mục 7.2). Lịch mẫu: thứ Hai 06/04/2026; ngày làm việc là thứ Hai – thứ Sáu.
 Mặc định 8 giờ một ngày (40 giờ/tuần), vàng tới 125%, trần ngày 12 giờ, trần vượt tháng 40 giờ.
 */
class WorkloadCalculatorTest {

    private static final LocalDate MON = LocalDate.of(2026, 4, 6);
    private static final UUID HRM = UUID.randomUUID();
    private static final UUID CRM = UUID.randomUUID();
    private static final Thresholds T = Thresholds.DEFAULT;

    // ===== Rải giờ

    @Test
    void fortyHoursOverTenWorkingDaysIsFourHoursADay() {
        Spread spread = spread(item(2400, MON, MON.plusDays(11)), days(MON, MON.plusDays(13)), MON);

        assertThat(spread.minutes()).hasSize(10).allSatisfy((day, minutes) -> assertThat(minutes).isEqualTo(240));
        assertThat(spread.minutes()).doesNotContainKeys(MON.plusDays(5), MON.plusDays(6)); // cuối tuần
        assertThat(spread.overdue()).isFalse();
    }

    @Test
    void fullDayLeaveGetsNothingAndHalfDayGetsHalf() {
        LocalDate thu = MON.plusDays(3);
        LocalDate fri = MON.plusDays(4);
        PersonDays days = CapacityCalculator.personDays(weekdays(MON, fri),
                Map.of(thu, leave(thu, true, true), fri, leave(fri, true, false)), 480, Map.of());

        Spread spread = spread(item(840, MON, fri), days, MON);

        assertThat(spread.minutes()).containsExactlyInAnyOrderEntriesOf(Map.of(
                MON, 240, MON.plusDays(1), 240, MON.plusDays(2), 240, fri, 120));
    }

    @Test
    void whatIsLeftIsSpreadFromTodayWhenTheTaskStartedEarlier() {
        LocalDate today = MON.plusDays(7);
        Spread spread = spread(item(600, MON, MON.plusDays(11)), days(MON, MON.plusDays(13)), today);

        assertThat(spread.minutes().firstKey()).isEqualTo(today);
        assertThat(spread.minutes()).hasSize(5).allSatisfy((day, minutes) -> assertThat(minutes).isEqualTo(120));
    }

    @Test
    void noStartDateMeansFromToday() {
        Spread spread = spread(item(300, null, MON.plusDays(4)), days(MON, MON.plusDays(6)), MON.plusDays(2));

        assertThat(spread.minutes()).containsOnlyKeys(MON.plusDays(2), MON.plusDays(3), MON.plusDays(4));
    }

    @Test
    void noDueDateIsUnscheduled() {
        PersonDays days = days(MON, MON.plusDays(6));
        assertThat(WorkloadCalculator.spread(item(300, null, null), days, MON)).isEmpty();
        assertThat(WorkloadCalculator.spread(item(300, MON, null), days, MON)).isEmpty();
    }

    @Test
    void overdueWorkGoesIntoTheRestOfThisWeek() {
        PersonDays days = days(MON.minusDays(7), MON.plusDays(13));
        Spread spread = spread(item(300, MON.minusDays(7), MON.minusDays(3)), days, MON.plusDays(2));

        assertThat(spread.overdue()).isTrue();
        assertThat(spread.minutes()).containsExactlyInAnyOrderEntriesOf(Map.of(
                MON.plusDays(2), 100, MON.plusDays(3), 100, MON.plusDays(4), 100));

        // Hôm nay thứ Bảy: tuần này hết ngày làm, dồn vào thứ Hai tới
        Spread weekend = spread(item(300, MON.minusDays(7), MON.minusDays(3)), days, MON.plusDays(5));
        assertThat(weekend.minutes()).containsExactlyEntriesOf(Map.of(MON.plusDays(7), 300));
    }

    @Test
    void roundingKeepsTheExactTotal() {
        Spread spread = spread(item(100, MON, MON.plusDays(2)), days(MON, MON.plusDays(6)), MON);

        assertThat(spread.minutes().values()).containsExactly(34, 33, 33);
        assertThat(spread.minutesBetween(MON, MON.plusDays(6))).isEqualTo(100);
    }

    @Test
    void doneOrEmptyTaskHasNoLoad() {
        Spread spread = spread(item(0, MON, MON.plusDays(4)), days(MON, MON.plusDays(6)), MON);
        assertThat(spread.minutes()).isEmpty();
    }

    // ===== Ba vùng

    @Test
    void weekZonesAtTheBoundaries() {
        assertThat(weekZone(2400)).isEqualTo(WorkloadZone.GREEN);   // 100%
        assertThat(weekZone(2401)).isEqualTo(WorkloadZone.YELLOW);
        assertThat(weekZone(3000)).isEqualTo(WorkloadZone.YELLOW);  // 125%
        assertThat(weekZone(3001)).isEqualTo(WorkloadZone.RED);
    }

    @Test
    void yellowWeekGivesItsReasonAndPeak() {
        PersonDays days = days(MON, MON.plusDays(6));
        LoadAssessment result = assess(days, MON, MON.plusDays(4), item(2880, MON, MON.plusDays(4)));

        assertThat(result.zone()).isEqualTo(WorkloadZone.YELLOW);
        assertThat(result.reasons()).containsExactly(ZoneReason.WEEK_OVER_CAPACITY);
        assertThat(result.peakWeek().percent()).isEqualTo(120);
        assertThat(result.peakWeek().loadMinutes()).isEqualTo(2880);
    }

    @Test
    void aDayAboveTwelveHoursIsRedEvenInALightWeek() {
        PersonDays days = days(MON, MON.plusDays(6));
        LoadAssessment result = assess(days, MON, MON.plusDays(4), item(780, MON.plusDays(1), MON.plusDays(1)));

        assertThat(result.peakWeek().zone()).isEqualTo(WorkloadZone.GREEN);
        assertThat(result.zone()).isEqualTo(WorkloadZone.RED);
        assertThat(result.reasons()).containsExactly(ZoneReason.DAY_OVER_MAX);
        assertThat(result.firstDayOverMax()).isEqualTo(MON.plusDays(1));
    }

    @Test
    void overdueWorkDoesNotTriggerTheDayLimit() {
        LocalDate friday = MON.plusDays(4);
        PersonDays days = days(MON.minusDays(7), MON.plusDays(6));
        // Quá hạn, hôm nay thứ Sáu: cả 13 giờ dồn vào hôm nay nhưng không làm đỏ
        Spread late = spread(item(780, MON.minusDays(7), MON.minusDays(3)), days, friday);

        LoadAssessment result = WorkloadCalculator.assess(List.of(late), days, MON, friday, T);

        assertThat(late.minutes()).containsExactlyEntriesOf(Map.of(friday, 780));
        assertThat(result.zone()).isEqualTo(WorkloadZone.GREEN);
        assertThat(result.peakWeek().overdueMinutes()).isEqualTo(780);
    }

    @Test
    void noCapacityWithWorkLeftIsRed() {
        LocalDate fri = MON.plusDays(4);
        Map<LocalDate, LeaveDay> wholeWeek = new java.util.HashMap<>();
        weekdays(MON, fri).forEach(day -> wholeWeek.put(day, leave(day, true, true)));
        PersonDays days = CapacityCalculator.personDays(weekdays(MON, fri), wholeWeek, 480, Map.of());

        Spread spread = spread(item(600, MON, fri), days, MON);
        LoadAssessment result = WorkloadCalculator.assess(List.of(spread), days, MON, fri, T);

        // Việc vẫn phải làm: chia đều cho ngày làm việc của văn phòng
        assertThat(spread.minutes()).hasSize(5);
        assertThat(result.zone()).isEqualTo(WorkloadZone.RED);
        assertThat(result.reasons()).containsExactly(ZoneReason.NO_CAPACITY);
        assertThat(result.peakWeek().percent()).isNull();
    }

    @Test
    void monthOvertimeAboveFortyHoursIsRedEvenWhenEveryWeekIsYellow() {
        // Tháng 4/2026 có 5 tuần tính vào tháng: 30/03 (thứ Năm 02/04) tới 27/04 (thứ Năm 30/04, vắt sang tháng 5)
        LocalDate first = LocalDate.of(2026, 3, 30);
        LocalDate lastFriday = LocalDate.of(2026, 5, 1);
        PersonDays days = days(first, lastFriday.plusDays(2));
        LoadItem fiveYellowWeeks = item(25 * 588, first, lastFriday); // 49 giờ/tuần = 122,5%

        LoadAssessment result = assess(days, first, MON, MON.plusDays(4), fiveYellowWeeks);

        assertThat(result.weeks()).singleElement().satisfies(week -> assertThat(week.zone()).isEqualTo(WorkloadZone.YELLOW));
        assertThat(result.monthOvertimeMinutes()).containsExactlyEntriesOf(Map.of(YearMonth.of(2026, Month.APRIL), 5 * 540));
        assertThat(result.zone()).isEqualTo(WorkloadZone.RED);
        assertThat(result.reasons()).containsExactly(ZoneReason.WEEK_OVER_CAPACITY, ZoneReason.MONTH_OVERTIME);

        // Bốn tuần vàng (06/04 – 01/05): 36 giờ vượt, chưa quá 40. Tuần 27/04 vắt tháng vẫn tính vào tháng 4.
        LoadAssessment four = assess(days, MON, MON, MON.plusDays(4), item(20 * 588, MON, lastFriday));
        assertThat(four.monthOvertimeMinutes()).containsEntry(YearMonth.of(2026, Month.APRIL), 4 * 540);
        assertThat(four.zone()).isEqualTo(WorkloadZone.YELLOW);
    }

    // ===== OT đã duyệt (ot-kpi.md mục 1.6): cộng vào năng lực, đếm vào giờ làm thêm của tháng

    @Test
    void workIsSpreadOntoASaturdayWithOvertime() {
        LocalDate saturday = MON.plusDays(5);
        PersonDays days = withOvertime(MON, MON.plusDays(6), Map.of(saturday, 240));

        Spread spread = spread(item(2640, MON, MON.plusDays(6)), days, MON);

        assertThat(spread.minutes()).containsEntry(saturday, 240).containsEntry(MON, 480)
                .doesNotContainKey(MON.plusDays(6));
    }

    @Test
    void overtimeTurnsAnOverfullWeekGreen() {
        LocalDate fri = MON.plusDays(4);
        LoadItem fortySixHours = item(46 * 60, MON, fri);

        assertThat(assess(days(MON, MON.plusDays(6)), MON, fri, fortySixHours).zone()).isEqualTo(WorkloadZone.YELLOW);

        // 3 giờ OT thứ Ba + 3 giờ thứ Tư: mỗi ngày 11 giờ, dưới trần 12 giờ một ngày
        LoadAssessment withSixHours = assess(withOvertime(MON, MON.plusDays(6),
                Map.of(MON.plusDays(1), 180, MON.plusDays(2), 180)), MON, fri, fortySixHours);
        assertThat(withSixHours.zone()).isEqualTo(WorkloadZone.GREEN);
        assertThat(withSixHours.peakWeek().capacityMinutes()).isEqualTo(46 * 60);
        assertThat(withSixHours.monthOvertimeMinutes()).containsEntry(YearMonth.of(2026, Month.APRIL), 360);
    }

    @Test
    void monthOvertimeCountsApprovedOvertimePlusWhatIsStillOver() {
        LocalDate first = LocalDate.of(2026, 3, 30);
        LocalDate fri = MON.plusDays(4);
        // 31 giờ OT trong tháng 4 (14–16/04) + OT 01/05: tuần 27/04 thuộc tháng 4, nhưng OT tính theo ngày nên vào tháng 5
        Map<LocalDate, Integer> overtime = Map.of(LocalDate.of(2026, 4, 14), 620, LocalDate.of(2026, 4, 15), 620,
                LocalDate.of(2026, 4, 16), 620, LocalDate.of(2026, 5, 1), 500);
        PersonDays days = withOvertime(first, LocalDate.of(2026, 5, 3), overtime);
        LoadItem tenHoursOver = item(50 * 60, MON, fri); // tuần 06/04: 50/40 giờ = 125%, vẫn vàng

        LoadAssessment result = assess(days, MON, fri, tenHoursOver);

        assertThat(result.monthOvertimeMinutes()).containsExactlyEntriesOf(
                Map.of(YearMonth.of(2026, Month.APRIL), 1860 + 600));
        assertThat(result.zone()).isEqualTo(WorkloadZone.RED);
        assertThat(result.reasons()).containsExactly(ZoneReason.WEEK_OVER_CAPACITY, ZoneReason.MONTH_OVERTIME);

        // 30 giờ OT + 10 giờ vượt = đúng 40 giờ: chưa quá trần
        PersonDays thirty = withOvertime(first, LocalDate.of(2026, 5, 3), Map.of(LocalDate.of(2026, 4, 14), 600,
                LocalDate.of(2026, 4, 15), 600, LocalDate.of(2026, 4, 16), 600));
        LoadAssessment atCap = assess(thirty, MON, fri, tenHoursOver);
        assertThat(atCap.monthOvertimeMinutes()).containsEntry(YearMonth.of(2026, Month.APRIL), 2400);
        assertThat(atCap.zone()).isEqualTo(WorkloadZone.YELLOW);
    }

    // ===== Ví dụ HRM / CRM (ghi chú workload mục 3.5): ngưỡng minh hoạ 20 giờ/tuần = 4 giờ/ngày

    @Test
    void hrmCrmExample() {
        Thresholds twentyHours = new Thresholds(240, 125, 720, 2400);
        LocalDate today = LocalDate.of(2026, 2, 2);
        PersonDays days = CapacityCalculator.personDays(weekdays(today, LocalDate.of(2026, 6, 30)), Map.of(), 240, Map.of());
        LocalDate crmStart = LocalDate.of(2026, 4, 4);
        LocalDate crmEnd = LocalDate.of(2026, 6, 4);

        LoadItem hrm2 = perWeek(HRM, 6, LocalDate.of(2026, 2, 1), LocalDate.of(2026, 5, 3));
        LoadItem crm1 = perWeek(CRM, 8, crmStart, crmEnd);

        // HRM-1 xong 03/04, trước khi CRM-1 bắt đầu: tuần cao nhất 14/20 → xanh
        LoadItem hrm1 = perWeek(HRM, 8, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 4, 3));
        LoadAssessment fits = assessWith(twentyHours, days, today, crmStart, crmEnd, hrm1, hrm2, crm1);
        assertThat(fits.zone()).isEqualTo(WorkloadZone.GREEN);
        assertThat(fits.peakWeek().loadMinutes()).isEqualTo(14 * 60);
        assertThat(fits.peakWeek().percent()).isEqualTo(70);

        // HRM-1 kéo tới 03/06: 04/04 – 03/05 là 8 + 6 + 8 = 22/20 → vàng
        LoadItem hrm1Long = perWeek(HRM, 8, LocalDate.of(2026, 3, 1), LocalDate.of(2026, 6, 3));
        LoadAssessment busy = assessWith(twentyHours, days, today, crmStart, crmEnd, hrm1Long, hrm2, crm1);
        assertThat(busy.zone()).isEqualTo(WorkloadZone.YELLOW);
        assertThat(busy.peakWeek().loadMinutes()).isEqualTo(22 * 60);
        assertThat(busy.peakWeek().percent()).isEqualTo(110);
    }

    // ===== Hỗ trợ

    private static WorkloadZone weekZone(int minutes) {
        PersonDays days = days(MON, MON.plusDays(6));
        return assess(days, MON, MON.plusDays(4), item(minutes, MON, MON.plusDays(4))).peakWeek().zone();
    }

    private static LoadAssessment assess(PersonDays days, LocalDate from, LocalDate to, LoadItem... items) {
        return assess(days, from, from, to, items);
    }

    private static LoadAssessment assess(PersonDays days, LocalDate today, LocalDate from, LocalDate to,
                                         LoadItem... items) {
        return assessWith(T, days, today, from, to, items);
    }

    private static LoadAssessment assessWith(Thresholds thresholds, PersonDays days, LocalDate today, LocalDate from,
                                             LocalDate to, LoadItem... items) {
        List<Spread> spreads = java.util.Arrays.stream(items)
                .map(item -> WorkloadCalculator.spread(item, days, today).orElseThrow()).toList();
        return WorkloadCalculator.assess(spreads, days, from, to, thresholds);
    }

    /** Việc {@code hours} giờ mỗi tuần, tức {@code hours}/5 mỗi ngày làm việc, trong [start, end]. */
    private static LoadItem perWeek(UUID project, int hours, LocalDate start, LocalDate end) {
        return new LoadItem(UUID.randomUUID(), project, weekdays(start, end).size() * hours * 12,
                TaskSchedule.of(start, end, null, null));
    }

    private static Spread spread(LoadItem item, PersonDays days, LocalDate today) {
        return WorkloadCalculator.spread(item, days, today).orElseThrow();
    }

    private static LoadItem item(int minutes, LocalDate start, LocalDate end) {
        return new LoadItem(UUID.randomUUID(), HRM, minutes, TaskSchedule.of(start, end, null, null));
    }

    private static PersonDays days(LocalDate from, LocalDate to) {
        return CapacityCalculator.personDays(weekdays(from, to), Map.of(), 480, Map.of());
    }

    private static PersonDays withOvertime(LocalDate from, LocalDate to, Map<LocalDate, Integer> overtime) {
        return CapacityCalculator.personDays(weekdays(from, to), Map.of(), 480, overtime);
    }

    private static Set<LocalDate> weekdays(LocalDate from, LocalDate to) {
        Set<LocalDate> days = new TreeSet<>();
        for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
            if (day.getDayOfWeek() != DayOfWeek.SATURDAY && day.getDayOfWeek() != DayOfWeek.SUNDAY) {
                days.add(day);
            }
        }
        return days;
    }

    private static LeaveDay leave(LocalDate day, boolean morning, boolean afternoon) {
        return new LeaveDay(day, morning, afternoon, morning && afternoon ? BigDecimal.ONE : new BigDecimal("0.5"),
                "ANNUAL");
    }
}
