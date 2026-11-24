package com.hrmworkforce.backend.modules.kpi.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.ProjectRatingView;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.ReviewRow;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.ReviewTaskView;
import com.hrmworkforce.backend.modules.kpi.entity.KpiPeriod;
import com.hrmworkforce.backend.modules.kpi.entity.KpiProjectRating;
import com.hrmworkforce.backend.modules.kpi.entity.KpiReview;
import com.hrmworkforce.backend.modules.kpi.entity.KpiReviewTask;
import com.hrmworkforce.backend.modules.project.dto.ProjectSummary;
import com.hrmworkforce.backend.modules.project.service.ProjectQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.YearMonth;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// Dựng response KPI theo lô (tên người, mã dự án đọc một lần cho cả danh sách). Không kiểm quyền.
@Component
@RequiredArgsConstructor
class KpiViews {

    // Cờ nút cho người đang gọi API.
    record Flags(boolean canAdjust, boolean canLock, boolean canUnlock) {
        static final Flags NONE = new Flags(false, false, false);
    }

    private final EmployeeQueryService employeeQueryService;
    private final ProjectQueryService projectQueryService;

    // Sắp theo tên nhân viên.
    List<ReviewRow> rows(KpiPeriod period, Collection<KpiReview> reviews, Function<KpiReview, Flags> flags) {
        Set<UUID> ids = new HashSet<>();
        for (KpiReview r : reviews) {
            Stream.of(r.getEmployeeId(), r.getAdjustedByEmployeeId(), r.getLockedByEmployeeId())
                    .filter(Objects::nonNull).forEach(ids::add);
        }
        Map<UUID, EmployeeSummary> people = employees(ids);
        String month = month(period);
        return reviews.stream()
                .map(r -> row(month, r, people, flags.apply(r)))
                .sorted(Comparator.comparing(ReviewRow::employeeName, Comparator.nullsLast(String::compareTo))
                        .thenComparing(ReviewRow::employeeId))
                .toList();
    }

    ReviewRow row(KpiPeriod period, KpiReview review, Flags flags) {
        return rows(period, List.of(review), r -> flags).getFirst();
    }

    List<ReviewTaskView> tasks(List<KpiReviewTask> tasks) {
        Map<UUID, ProjectSummary> projects = projects(tasks.stream().map(KpiReviewTask::getProjectId).toList());
        return tasks.stream().map(t -> new ReviewTaskView(t.getTaskId(), t.getTaskKey(), t.getProjectId(),
                codeOf(projects.get(t.getProjectId())), t.getBaselineMinutes(), t.isNoBaseline(),
                t.getBaselineDueDate(), t.getCompletedAt(), t.isOnTime())).toList();
    }

    List<ProjectRatingView> ratings(List<KpiProjectRating> ratings) {
        Map<UUID, ProjectSummary> projects = projects(ratings.stream().map(KpiProjectRating::getProjectId).toList());
        Map<UUID, EmployeeSummary> raters = employees(ratings.stream().map(KpiProjectRating::getRaterEmployeeId)
                .collect(Collectors.toSet()));
        return ratings.stream()
                .map(r -> {
                    ProjectSummary p = projects.get(r.getProjectId());
                    EmployeeSummary rater = raters.get(r.getRaterEmployeeId());
                    return new ProjectRatingView(r.getProjectId(), p == null ? null : p.code(),
                            p == null ? null : p.name(), r.getRaterEmployeeId(),
                            rater == null ? null : rater.fullName(), r.getRating(), r.getNote(), r.getRatedAt());
                })
                .sorted(Comparator.comparing(ProjectRatingView::projectCode, Comparator.nullsLast(String::compareTo)))
                .toList();
    }

    Map<UUID, EmployeeSummary> employees(Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        Map<UUID, EmployeeSummary> result = new HashMap<>();
        employeeQueryService.findByIds(ids).forEach(e -> result.put(e.id(), e));
        return result;
    }

    Map<UUID, ProjectSummary> projects(Collection<UUID> ids) {
        Set<UUID> distinct = new HashSet<>(ids);
        if (distinct.isEmpty()) {
            return Map.of();
        }
        Map<UUID, ProjectSummary> result = new HashMap<>();
        projectQueryService.findAll(distinct).forEach(p -> result.put(p.id(), p));
        return result;
    }

    static String month(KpiPeriod period) {
        return YearMonth.from(period.getPeriodMonth()).toString();
    }

    private static String codeOf(ProjectSummary project) {
        return project == null ? null : project.code();
    }

    private static ReviewRow row(String month, KpiReview r, Map<UUID, EmployeeSummary> people, Flags flags) {
        EmployeeSummary e = people.get(r.getEmployeeId());
        EmployeeSummary adjustedBy = r.getAdjustedByEmployeeId() == null ? null : people.get(r.getAdjustedByEmployeeId());
        EmployeeSummary lockedBy = r.getLockedByEmployeeId() == null ? null : people.get(r.getLockedByEmployeeId());
        return new ReviewRow(r.getId(), month, r.getEmployeeId(), e == null ? null : e.employeeCode(),
                e == null ? null : e.fullName(), r.getOfficeId(), e == null ? null : e.departmentId(), r.getStatus(),
                r.getTaskMinutes(), r.getOnTimeMinutes(), r.getNoBaselineTasks(), r.getOnTimeRatio(),
                r.getOnTimeScore(), r.getPaidUnits(), r.getStandardDays(), r.getAttendanceRatio(),
                r.getAttendanceScore(), r.getRatingProjects(), r.getRatedProjects(), r.getRatingScore(),
                r.getRatedProjects() < r.getRatingProjects(), r.getMachineCoefficient(), r.getAdjustedCoefficient(),
                r.getAdjustReason(), r.getAdjustedByEmployeeId(), adjustedBy == null ? null : adjustedBy.fullName(),
                r.getAdjustedAt(), r.finalCoefficient(), r.getLockedByEmployeeId(),
                lockedBy == null ? null : lockedBy.fullName(), r.getLockedAt(), r.getComputedAt(), flags.canAdjust(),
                flags.canLock(), flags.canUnlock());
    }
}
