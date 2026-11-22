package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.project.enums.RiskCode;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/*
 Hàm thuần tính năng lực, tải, rủi ro (đặc tả mục 6). Không đọc DB nên test được từng công thức.
 */
public final class CapacityCalculator {

    public static final int DAY_MINUTES = 480;

    private CapacityCalculator() {
    }

    // Số phút làm được từng ngày và các ngày nghỉ đã duyệt của một người.
    public record PersonDays(NavigableMap<LocalDate, Integer> minutes, Set<LocalDate> leaveDays,
                             Set<LocalDate> fullLeaveDays) {

        public int capacity(LocalDate from, LocalDate to) {
            if (to.isBefore(from)) {
                return 0;
            }
            return minutes.subMap(from, true, to, true).values().stream().mapToInt(Integer::intValue).sum();
        }

        public List<LocalDate> leaveBetween(LocalDate from, LocalDate to) {
            return leaveDays.stream().filter(d -> !d.isBefore(from) && !d.isAfter(to)).sorted().toList();
        }
    }

    public static PersonDays personDays(Set<LocalDate> workingDays, Map<LocalDate, LeaveDay> leave) {
        return personDays(workingDays, leave, DAY_MINUTES, Map.of());
    }

    /**
     * Năng lực theo ngày cho tính tải (README mục 7.2): {@code dayMinutes} × phần ngày đi làm (nghỉ nửa ngày còn một nửa,
     * nghỉ cả ngày 0) + phút cộng thêm của ngày đó.
     *
     * @param dayMinutes phút làm task được trong một ngày đủ (khóa chính sách {@code project.workload_task_hours_per_day})
     * @param extra      phút cộng thêm theo ngày, chỉ tính vào ngày làm việc; chỗ cắm giờ OT đã duyệt, hiện truyền rỗng
     */
    public static PersonDays personDays(Set<LocalDate> workingDays, Map<LocalDate, LeaveDay> leave, int dayMinutes,
                                        Map<LocalDate, Integer> extra) {
        NavigableMap<LocalDate, Integer> minutes = new TreeMap<>();
        Set<LocalDate> leaveDays = new TreeSet<>();
        Set<LocalDate> fullDays = new TreeSet<>();
        for (LocalDate day : workingDays) {
            LeaveDay off = leave.get(day);
            int base;
            if (off == null) {
                base = dayMinutes;
            } else {
                leaveDays.add(day);
                if (off.fullDay()) {
                    fullDays.add(day);
                }
                base = off.fullDay() ? 0 : dayMinutes / 2;
            }
            minutes.put(day, base + extra.getOrDefault(day, 0));
        }
        return new PersonDays(minutes, leaveDays, fullDays);
    }

    public static LocalDate mondayOf(LocalDate day) {
        return day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
    }

    public static List<RiskCode> risks(LocalDate today, LocalDate due, int remaining, boolean blocked, PersonDays days) {
        List<RiskCode> codes = new ArrayList<>();
        if (due == null) {
            if (blocked) {
                codes.add(RiskCode.BLOCKED);
            }
            return codes;
        }
        if (due.isBefore(today)) {
            codes.add(RiskCode.OVERDUE);
        } else {
            if (days.fullLeaveDays().contains(due)) {
                codes.add(RiskCode.DUE_ON_LEAVE);
            }
            if (days.capacity(today, due) < remaining) {
                codes.add(RiskCode.NOT_ENOUGH_TIME);
            }
            if (!days.leaveBetween(today, due).isEmpty() && !codes.contains(RiskCode.DUE_ON_LEAVE)) {
                codes.add(RiskCode.LEAVE_BEFORE_DUE);
            }
        }
        if (blocked) {
            codes.add(RiskCode.BLOCKED);
        }
        return codes;
    }

    public static boolean isHigh(List<RiskCode> codes) {
        return codes.contains(RiskCode.DUE_ON_LEAVE) || codes.contains(RiskCode.NOT_ENOUGH_TIME)
                || codes.contains(RiskCode.OVERDUE) || codes.contains(RiskCode.ASSIGNEE_UNAVAILABLE);
    }
}
