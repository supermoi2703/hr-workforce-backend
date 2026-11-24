package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.project.dto.AllocationView;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.LoadSummary;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.LoadWeek;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.service.CapacityCalculator.PersonDays;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.LoadAssessment;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.Spread;
import com.hrmworkforce.backend.modules.project.service.WorkloadCalculator.WorkloadWeek;
import com.hrmworkforce.backend.modules.project.service.WorkloadService.PersonWorkload;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Đổi tải tính từ task (README mục 7.2) sang các dạng màn hình và module khác đọc: tóm tắt vùng ({@link LoadSummary}) và
 * "% của từng dự án theo tuần" cho cổng {@link AllocationQueryService} (dashboard giữ nguyên công thức).
 */
public final class WorkloadViews {

    private WorkloadViews() {
    }

    public static LoadSummary summary(PersonWorkload workload, boolean withWeeks) {
        return summary(workload.assessment(), workload.unscheduledMinutes(), withWeeks);
    }

    public static LoadSummary summary(LoadAssessment assessment, int unscheduledMinutes, boolean withWeeks) {
        return new LoadSummary(assessment.zone(), assessment.reasons(),
                assessment.peakWeek() == null ? null : week(assessment.peakWeek()), unscheduledMinutes,
                withWeeks ? assessment.weeks().stream().map(WorkloadViews::week).toList() : List.of());
    }

    public static LoadWeek week(WorkloadWeek week) {
        return new LoadWeek(week.weekStart(), week.capacityMinutes(), week.loadMinutes(), week.percent(), week.zone(),
                week.overtimeMinutes());
    }

    /**
     * Một khoảng tham gia dự án (dòng PM hoặc thành viên, đã cắt theo ngày kết thúc dự kiến của dự án).
     *
     * @param to null = chưa có ngày kết thúc
     */
    public record Membership(UUID projectId, ProjectRole role, LocalDate from, LocalDate to) {
    }

    /**
     * "% của từng dự án theo tuần" của một người trong [from, to]: mỗi (dự án, tuần) một dòng, % = phút của dự án trong
     * tuần ÷ năng lực tuần (đã trừ nghỉ; tuần không còn năng lực thì so với tuần đủ). Dự án người đó đang tham gia luôn có
     * dòng, kể cả 0%; dự án có việc mà không còn dòng tham gia vẫn có dòng (vai trò MEMBER) khi % > 0.
     *
     * @param workload   tải của người đó; null = không có
     * @param codeOf     mã dự án theo id; null = dự án không còn chạy, bỏ qua
     * @param dayMinutes phút làm task một ngày đủ
     */
    public static List<AllocationView> allocationViews(UUID employeeId, PersonWorkload workload,
                                                       List<Membership> memberships, Function<UUID, String> codeOf,
                                                       LocalDate from, LocalDate to, int dayMinutes) {
        List<AllocationView> result = new ArrayList<>();
        PersonDays days = workload == null ? null : workload.days();
        List<Spread> spreads = workload == null ? List.of() : workload.spreads();
        Set<UUID> loaded = new LinkedHashSet<>();
        spreads.forEach(spread -> loaded.add(spread.projectId()));
        for (LocalDate week = CapacityCalculator.mondayOf(from); !week.isAfter(to); week = week.plusWeeks(1)) {
            LocalDate weekEnd = week.plusDays(6);
            LocalDate start = week.isBefore(from) ? from : week;
            LocalDate end = weekEnd.isAfter(to) ? to : weekEnd;
            int capacity = capacityOf(days, week, weekEnd, dayMinutes);
            Set<UUID> shown = new LinkedHashSet<>();
            for (Membership membership : memberships) {
                LocalDate rowStart = membership.from().isAfter(start) ? membership.from() : start;
                LocalDate rowEnd = membership.to() != null && membership.to().isBefore(end) ? membership.to() : end;
                String code = codeOf.apply(membership.projectId());
                if (rowEnd.isBefore(rowStart) || code == null) {
                    continue;
                }
                shown.add(membership.projectId());
                result.add(new AllocationView(membership.projectId(), code, employeeId, membership.role(),
                        percent(spreads, membership.projectId(), week, weekEnd, capacity), rowStart, rowEnd));
            }
            for (UUID projectId : loaded) {
                String code = codeOf.apply(projectId);
                if (shown.contains(projectId) || code == null) {
                    continue;
                }
                int percent = percent(spreads, projectId, week, weekEnd, capacity);
                if (percent > 0) {
                    result.add(new AllocationView(projectId, code, employeeId, ProjectRole.MEMBER, percent, start, end));
                }
            }
        }
        return result;
    }

    private static int capacityOf(PersonDays days, LocalDate week, LocalDate weekEnd, int dayMinutes) {
        if (days == null) {
            return 0;
        }
        int capacity = days.capacity(week, weekEnd);
        return capacity > 0 ? capacity : days.minutes().subMap(week, true, weekEnd, true).size() * dayMinutes;
    }

    private static int percent(List<Spread> spreads, UUID projectId, LocalDate week, LocalDate weekEnd, int capacity) {
        if (capacity <= 0) {
            return 0;
        }
        int minutes = spreads.stream().filter(s -> s.projectId().equals(projectId))
                .mapToInt(s -> s.minutesBetween(week, weekEnd)).sum();
        return (int) Math.round(100.0 * minutes / capacity);
    }
}
