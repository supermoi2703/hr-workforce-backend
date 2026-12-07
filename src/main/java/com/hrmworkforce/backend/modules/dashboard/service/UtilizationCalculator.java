package com.hrmworkforce.backend.modules.dashboard.service;

import com.hrmworkforce.backend.modules.project.dto.AllocationView;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Utilization theo kế hoạch của một người (README module dashboard mục 3). Thuần, không đọc DB
 * ({@code UtilizationCalculatorTest}).
 * <p>
 * Tính trên ngày làm việc theo lịch văn phòng (nghỉ phép không làm giảm kế hoạch). % trong ngày = tổng % các dòng phân bổ
 * phủ ngày đó. Kế hoạch của một khoảng = trung bình % các ngày làm việc trong khoảng.
 */
final class UtilizationCalculator {

    /** Số tuần trọn đã qua dùng cho tỷ lệ sử dụng thực tế. */
    static final int ACTUAL_WEEKS = 4;

    private UtilizationCalculator() {
    }

    /**
     * Kỳ của tỷ lệ sử dụng thực tế: {@link #ACTUAL_WEEKS} tuần trọn trước tuần chứa {@code today} (thứ Hai → Chủ nhật).
     * Giờ log chỉ có ở ngày đã qua, nên thực tế không tính trên khoảng đang xem (mặc định là các tuần tới).
     */
    static Period actualPeriod(LocalDate today) {
        LocalDate thisMonday = today.minusDays(today.getDayOfWeek().getValue() - 1L);
        return new Period(thisMonday.minusWeeks(ACTUAL_WEEKS), thisMonday.minusDays(1));
    }

    /** Giờ log ÷ năng lực, làm tròn; không có năng lực thì 0. Làm thêm giờ có thể vượt 100. */
    static int actualPercent(int loggedMinutes, int capacityMinutes) {
        return capacityMinutes <= 0 ? 0 : (int) Math.round(100.0 * loggedMinutes / capacityMinutes);
    }

    record Period(LocalDate from, LocalDate to) {
    }

    /**
     * @param plannedPercent  trung bình % mỗi ngày làm việc, làm tròn
     * @param billablePercent trung bình phần % ở dự án tính phí
     * @param maxDailyPercent % cao nhất trong một ngày làm việc
     * @param firstOverDay    ngày làm việc đầu tiên vượt trần; null = không vượt
     * @param allocated       có ít nhất một ngày làm việc có phân bổ (false = bench)
     * @param weeks           kế hoạch từng tuần, cùng thứ tự {@code weekStarts}; null = tuần không có ngày làm việc
     * @param weeksAllocated  tuần có phân bổ, cùng thứ tự
     */
    record PersonLoad(int plannedPercent, int billablePercent, int maxDailyPercent, LocalDate firstOverDay,
                      boolean allocated, List<Integer> weeks, List<Boolean> weeksAllocated) {
    }

    /**
     * @param workingDays ngày làm việc của người đó trong khoảng đang xem
     * @param rows        các dòng phân bổ của người đó ({@code AllocationQueryService}, đã cắt theo ngày kết thúc dự án)
     * @param billable    id các dự án tính phí
     * @param weekStarts  thứ Hai của các tuần đang xem
     * @param limit       trần % một ngày
     */
    static PersonLoad of(Collection<LocalDate> workingDays, List<AllocationView> rows, Set<UUID> billable,
                         List<LocalDate> weekStarts, int limit) {
        NavigableSet<LocalDate> days = new TreeSet<>(workingDays);
        long total = 0;
        long billableTotal = 0;
        int max = 0;
        LocalDate firstOver = null;
        boolean allocated = false;
        for (LocalDate day : days) {
            int percent = 0;
            int billablePart = 0;
            for (AllocationView row : rows) {
                if (covers(row, day)) {
                    percent += row.percent();
                    if (billable.contains(row.projectId())) {
                        billablePart += row.percent();
                    }
                }
            }
            total += percent;
            billableTotal += billablePart;
            max = Math.max(max, percent);
            allocated |= percent > 0;
            if (firstOver == null && percent > limit) {
                firstOver = day;
            }
        }
        List<Integer> weeks = new ArrayList<>();
        List<Boolean> weeksAllocated = new ArrayList<>();
        for (LocalDate week : weekStarts) {
            NavigableSet<LocalDate> inWeek = days.subSet(week, true, week.plusDays(6), true);
            if (inWeek.isEmpty()) {
                weeks.add(null);
                weeksAllocated.add(false);
                continue;
            }
            long sum = 0;
            for (LocalDate day : inWeek) {
                sum += percentOn(rows, day);
            }
            weeks.add(average(sum, inWeek.size()));
            weeksAllocated.add(sum > 0);
        }
        return new PersonLoad(average(total, days.size()), average(billableTotal, days.size()), max, firstOver,
                allocated, weeks, weeksAllocated);
    }

    /**
     * Phần thời gian của một người dành cho từng dự án, quy ra FTE (1,0 = toàn thời gian cả khoảng): với mỗi dự án,
     * trung bình % các ngày làm việc ÷ 100. Không có ngày làm việc thì rỗng.
     */
    static Map<UUID, Double> projectShares(Collection<LocalDate> workingDays, List<AllocationView> rows) {
        if (workingDays.isEmpty()) {
            return Map.of();
        }
        Map<UUID, Double> shares = new HashMap<>();
        for (LocalDate day : workingDays) {
            for (AllocationView row : rows) {
                if (covers(row, day)) {
                    shares.merge(row.projectId(), row.percent() / 100.0, Double::sum);
                }
            }
        }
        shares.replaceAll((project, total) -> total / workingDays.size());
        return shares;
    }

    /** Nhóm của histogram phân bố utilization. */
    static String bucket(int plannedPercent) {
        if (plannedPercent <= 0) {
            return "0";
        }
        if (plannedPercent <= 50) {
            return "1-50";
        }
        if (plannedPercent <= 80) {
            return "51-80";
        }
        return plannedPercent <= 100 ? "81-100" : "over-100";
    }

    static final List<String> BUCKETS = List.of("0", "1-50", "51-80", "81-100", "over-100");

    /** Trung bình làm tròn; không có mẫu thì 0. */
    static int average(long sum, int count) {
        return count == 0 ? 0 : (int) Math.round((double) sum / count);
    }

    private static int percentOn(List<AllocationView> rows, LocalDate day) {
        int percent = 0;
        for (AllocationView row : rows) {
            if (covers(row, day)) {
                percent += row.percent();
            }
        }
        return percent;
    }

    private static boolean covers(AllocationView row, LocalDate day) {
        return !row.fromDate().isAfter(day) && (row.toDate() == null || !row.toDate().isBefore(day));
    }
}
