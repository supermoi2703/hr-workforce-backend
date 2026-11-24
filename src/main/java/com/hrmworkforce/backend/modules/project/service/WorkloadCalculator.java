package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.project.enums.WorkloadZone;
import com.hrmworkforce.backend.modules.project.enums.ZoneReason;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Hàm thuần tính tải theo task (workload bước 2, README module project mục 7.2): rải phần còn lại của từng việc lên các
 * ngày đi làm, rồi xếp vùng xanh / vàng / đỏ theo tuần, ngày và tháng. Không đọc DB ({@code WorkloadCalculatorTest});
 * đọc dữ liệu ở {@link WorkloadService}.
 */
public final class WorkloadCalculator {

    private WorkloadCalculator() {
    }

    /**
     * Một việc cần tính tải.
     *
     * @param remainingMinutes phần còn lại (ước lượng − đã log; xong thì 0)
     * @param schedule         khoảng ngày hiệu lực ({@link TaskSchedule}, ngày trống lấy theo sprint)
     */
    public record LoadItem(UUID taskId, UUID projectId, int remainingMinutes, TaskSchedule schedule) {
    }

    /**
     * Phút của một việc rải theo ngày.
     *
     * @param overdue true = việc đã quá hạn, phần còn lại dồn vào tuần này; không dùng để xét trần giờ một ngày
     */
    public record Spread(UUID taskId, UUID projectId, NavigableMap<LocalDate, Integer> minutes, boolean overdue) {

        public int minutesBetween(LocalDate from, LocalDate to) {
            if (to.isBefore(from)) {
                return 0;
            }
            return minutes.subMap(from, true, to, true).values().stream().mapToInt(Integer::intValue).sum();
        }
    }

    /**
     * Ngưỡng, đọc từ chính sách ở {@link WorkloadService}.
     *
     * @param dayMinutes              phút làm task trong một ngày đủ ({@code project.workload_task_hours_per_day})
     * @param yellowMaxPercent        mốc trên của vùng vàng ({@code project.workload_yellow_max_percent})
     * @param dayMaxMinutes           trần phút một ngày ({@code project.workload_day_max_hours})
     * @param monthOvertimeMaxMinutes trần phút làm thêm trong một tháng ({@code payroll.ot_monthly_hour_cap}, dùng chung với
     *                                lương và phiếu OT)
     */
    public record Thresholds(int dayMinutes, int yellowMaxPercent, int dayMaxMinutes, int monthOvertimeMaxMinutes) {

        /** Giá trị mặc định của các khóa chính sách: 8 giờ, 125%, 12 giờ, 40 giờ. */
        public static final Thresholds DEFAULT = new Thresholds(480, 125, 720, 2400);
    }

    /**
     * Một tuần của một người.
     *
     * @param weekStart      thứ Hai
     * @param loadMinutes    tổng phút đã rải vào tuần, gồm cả phần quá hạn
     * @param overdueMinutes phần của việc quá hạn
     * @param percent        tải ÷ năng lực, làm tròn; null khi năng lực bằng 0 mà vẫn có tải
     * @param overtimeMinutes phút OT đã duyệt trong tuần, đã nằm trong năng lực
     */
    public record WorkloadWeek(LocalDate weekStart, int capacityMinutes, int loadMinutes, int overdueMinutes,
                               Integer percent, WorkloadZone zone, int overtimeMinutes) {

        public WorkloadWeek(LocalDate weekStart, int capacityMinutes, int loadMinutes, int overdueMinutes,
                            Integer percent, WorkloadZone zone) {
            this(weekStart, capacityMinutes, loadMinutes, overdueMinutes, percent, zone, 0);
        }
    }

    /**
     * Kết quả xếp vùng trong một khoảng ngày.
     *
     * @param zone                 vùng nặng nhất trong các luật
     * @param reasons              lý do vàng / đỏ, theo thứ tự tuần → ngày → tháng; rỗng khi xanh
     * @param weeks                các tuần giao với khoảng đang xét
     * @param peakWeek             tuần nặng nhất; null khi không có tuần nào
     * @param firstDayOverMax      ngày đầu tiên quá trần giờ một ngày; null = không có
     * @param monthOvertimeMinutes phút làm thêm theo tháng (OT đã duyệt + tải vượt năng lực), các tháng giao với khoảng đang
     *                             xét (có thể 0)
     */
    public record LoadAssessment(WorkloadZone zone, List<ZoneReason> reasons, List<WorkloadWeek> weeks,
                                 WorkloadWeek peakWeek, LocalDate firstDayOverMax,
                                 Map<YearMonth, Integer> monthOvertimeMinutes) {
    }

    /**
     * Rải phần còn lại của một việc (README mục 7.2, bảng các trường hợp):
     * <ul>
     *     <li>không có hạn hiệu lực: chưa lên lịch, trả rỗng;</li>
     *     <li>hạn đã qua: quá hạn, rải lên các ngày đi làm còn lại của tuần này (gồm hôm nay); tuần này hết ngày làm thì
     *     dồn vào ngày làm đầu tiên sau đó;</li>
     *     <li>còn lại: rải từ max(hôm nay, ngày bắt đầu) tới hạn; không có ngày bắt đầu thì từ hôm nay.</li>
     * </ul>
     * Chia theo tỉ lệ năng lực từng ngày (nghỉ nửa ngày nhận nửa phần). Khoảng không có ngày nào còn năng lực thì chia đều
     * cho ngày làm việc của văn phòng, không có nữa thì dồn vào hạn: việc vẫn phải làm, vùng đỏ sẽ báo.
     *
     * @param days năng lực theo ngày, phải phủ từ hôm nay tới hạn của việc
     */
    public static Optional<Spread> spread(LoadItem item, PersonDays days, LocalDate today) {
        TaskSchedule schedule = item.schedule();
        if (schedule == null || schedule.end() == null) {
            return Optional.empty();
        }
        NavigableMap<LocalDate, Integer> result = new TreeMap<>();
        boolean overdue = schedule.end().isBefore(today);
        if (item.remainingMinutes() <= 0) {
            return Optional.of(new Spread(item.taskId(), item.projectId(), result, overdue));
        }
        Map<LocalDate, Integer> weights;
        if (overdue) {
            weights = positive(days.minutes(), today, today.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY)));
            if (weights.isEmpty()) {
                weights = days.minutes().tailMap(today, true).entrySet().stream()
                        .filter(entry -> entry.getValue() > 0).findFirst()
                        .map(entry -> Map.of(entry.getKey(), 1)).orElse(Map.of(today, 1));
            }
        } else {
            LocalDate start = schedule.start() == null || schedule.start().isBefore(today) ? today : schedule.start();
            LocalDate end = schedule.end();
            weights = positive(days.minutes(), start, end);
            if (weights.isEmpty()) {
                weights = new LinkedHashMap<>();
                for (LocalDate day : days.minutes().subMap(start, true, end, true).keySet()) {
                    weights.put(day, 1);
                }
            }
            if (weights.isEmpty()) {
                weights = Map.of(end, 1);
            }
        }
        distribute(item.remainingMinutes(), weights, result);
        return Optional.of(new Spread(item.taskId(), item.projectId(), result, overdue));
    }

    /**
     * Xếp vùng của một người trong [from, to] (README mục 7.2):
     * <ul>
     *     <li>tuần: tải ≤ năng lực là xanh, ≤ mốc vàng là vàng, trên nữa là đỏ; năng lực 0 mà có tải là đỏ;</li>
     *     <li>ngày: tải không tính phần quá hạn vượt trần giờ một ngày là đỏ;</li>
     *     <li>tháng: giờ làm thêm = phút OT đã duyệt có ngày trong tháng ({@link PersonDays#extraMinutes}) + phần tải vẫn vượt
     *     năng lực (đã gồm OT) của các tuần trong tháng (tuần thuộc tháng chứa thứ Năm của nó); vượt trần là đỏ. Xét đủ các
     *     tuần của những tháng giao với khoảng, nên {@code days} phải phủ trọn các tháng đó.</li>
     * </ul>
     */
    public static LoadAssessment assess(List<Spread> spreads, PersonDays days, LocalDate from, LocalDate to,
                                        Thresholds thresholds) {
        NavigableMap<LocalDate, Integer> load = new TreeMap<>();
        NavigableMap<LocalDate, Integer> overdue = new TreeMap<>();
        for (Spread spread : spreads) {
            spread.minutes().forEach((day, minutes) -> {
                load.merge(day, minutes, Integer::sum);
                if (spread.overdue()) {
                    overdue.merge(day, minutes, Integer::sum);
                }
            });
        }
        WorkloadZone zone = WorkloadZone.GREEN;
        Set<ZoneReason> reasons = new LinkedHashSet<>();

        List<WorkloadWeek> weeks = new ArrayList<>();
        for (LocalDate week = CapacityCalculator.mondayOf(from); !week.isAfter(to); week = week.plusWeeks(1)) {
            WorkloadWeek row = week(week, days, load, overdue, thresholds);
            weeks.add(row);
            zone = zone.max(row.zone());
            if (row.zone() != WorkloadZone.GREEN) {
                reasons.add(row.capacityMinutes() == 0 ? ZoneReason.NO_CAPACITY : ZoneReason.WEEK_OVER_CAPACITY);
            }
        }

        LocalDate firstDayOverMax = null;
        for (Map.Entry<LocalDate, Integer> entry : load.subMap(from, true, to, true).entrySet()) {
            if (entry.getValue() - overdue.getOrDefault(entry.getKey(), 0) > thresholds.dayMaxMinutes()) {
                firstDayOverMax = entry.getKey();
                break;
            }
        }
        if (firstDayOverMax != null) {
            zone = WorkloadZone.RED;
            reasons.add(ZoneReason.DAY_OVER_MAX);
        }

        Map<YearMonth, Integer> months = new LinkedHashMap<>();
        for (YearMonth month = YearMonth.from(from); !month.isAfter(YearMonth.from(to)); month = month.plusMonths(1)) {
            int over = days.extraMinutes(month.atDay(1), month.atEndOfMonth());
            LocalDate first = CapacityCalculator.mondayOf(month.atDay(1));
            for (LocalDate week = first; !week.isAfter(month.atEndOfMonth()); week = week.plusWeeks(1)) {
                if (YearMonth.from(week.plusDays(3)).equals(month)) {
                    WorkloadWeek row = week(week, days, load, overdue, thresholds);
                    over += Math.max(0, row.loadMinutes() - row.capacityMinutes());
                }
            }
            months.put(month, over);
            if (over > thresholds.monthOvertimeMaxMinutes()) {
                zone = WorkloadZone.RED;
                reasons.add(ZoneReason.MONTH_OVERTIME);
            }
        }

        WorkloadWeek peak = weeks.stream().max(Comparator.comparingDouble(WorkloadCalculator::ratio)).orElse(null);
        return new LoadAssessment(zone, List.copyOf(reasons), List.copyOf(weeks), peak, firstDayOverMax,
                Collections.unmodifiableMap(months));
    }

    private static WorkloadWeek week(LocalDate week, PersonDays days, NavigableMap<LocalDate, Integer> load,
                                     NavigableMap<LocalDate, Integer> overdue, Thresholds thresholds) {
        LocalDate end = week.plusDays(6);
        int capacity = days.capacity(week, end);
        int minutes = sum(load, week, end);
        int late = sum(overdue, week, end);
        WorkloadZone zone;
        Integer percent;
        if (capacity == 0) {
            percent = minutes == 0 ? 0 : null;
            zone = minutes == 0 ? WorkloadZone.GREEN : WorkloadZone.RED;
        } else {
            percent = (int) Math.round(100.0 * minutes / capacity);
            if (minutes <= capacity) {
                zone = WorkloadZone.GREEN;
            } else if ((long) minutes * 100 <= (long) capacity * thresholds.yellowMaxPercent()) {
                zone = WorkloadZone.YELLOW;
            } else {
                zone = WorkloadZone.RED;
            }
        }
        return new WorkloadWeek(week, capacity, minutes, late, percent, zone, days.extraMinutes(week, end));
    }

    private static double ratio(WorkloadWeek week) {
        if (week.capacityMinutes() == 0) {
            return week.loadMinutes() == 0 ? 0 : Double.POSITIVE_INFINITY;
        }
        return (double) week.loadMinutes() / week.capacityMinutes();
    }

    private static int sum(NavigableMap<LocalDate, Integer> values, LocalDate from, LocalDate to) {
        return values.subMap(from, true, to, true).values().stream().mapToInt(Integer::intValue).sum();
    }

    private static Map<LocalDate, Integer> positive(NavigableMap<LocalDate, Integer> minutes, LocalDate from,
                                                    LocalDate to) {
        Map<LocalDate, Integer> result = new LinkedHashMap<>();
        if (to.isBefore(from)) {
            return result;
        }
        minutes.subMap(from, true, to, true).forEach((day, value) -> {
            if (value > 0) {
                result.put(day, value);
            }
        });
        return result;
    }

    /**
     * Chia {@code total} theo trọng số, làm tròn kiểu phần dư lớn nhất để tổng đúng bằng {@code total}; phần dư bằng nhau
     * thì ngày sớm hơn nhận trước.
     */
    static void distribute(int total, Map<LocalDate, Integer> weights, NavigableMap<LocalDate, Integer> into) {
        long weightSum = weights.values().stream().mapToLong(Integer::longValue).sum();
        List<Map.Entry<LocalDate, Long>> remainders = new ArrayList<>();
        int given = 0;
        for (Map.Entry<LocalDate, Integer> entry : new TreeMap<>(weights).entrySet()) {
            long exact = (long) total * entry.getValue();
            int share = (int) (exact / weightSum);
            into.put(entry.getKey(), share);
            given += share;
            remainders.add(Map.entry(entry.getKey(), exact % weightSum));
        }
        remainders.sort(Map.Entry.<LocalDate, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()));
        for (int i = 0; i < total - given; i++) {
            into.merge(remainders.get(i).getKey(), 1, Integer::sum);
        }
        into.values().removeIf(minutes -> minutes == 0);
    }
}
