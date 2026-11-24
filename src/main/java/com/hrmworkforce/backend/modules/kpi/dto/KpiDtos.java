package com.hrmworkforce.backend.modules.kpi.dto;

import com.hrmworkforce.backend.modules.kpi.enums.KpiPeriodStatus;
import com.hrmworkforce.backend.modules.kpi.enums.KpiReviewStatus;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/*
 Request / response của API KPI (hợp đồng docs/de-xuat/kpi-api.md). Tháng dạng yyyy-MM. Hệ số 3 chữ số, tỷ lệ và điểm
 thành phần 4 chữ số; không có số tiền nào. Các cờ can* tính cho người đang gọi API, FE chỉ hiện nút theo cờ.
 */
public final class KpiDtos {

    private KpiDtos() {
    }

    // ===== request =====

    // PM chấm 1-5 một người ở một dự án trong tháng; chấm lại thì ghi đè.
    public record RatingRequest(@NotBlank String month, @NotNull UUID projectId, @NotNull UUID employeeId,
                                @NotNull @Min(1) @Max(5) Integer rating, @Size(max = 500) String note) {
    }

    // Sếp trực tiếp sửa hệ số cuối (bắt buộc lý do); coefficient null = bỏ sửa, quay về số máy.
    public record AdjustRequest(BigDecimal coefficient, @Size(max = 500) String reason) {
    }

    public record ReasonRequest(@Size(max = 500) String reason) {
    }

    public record TransitionRequest(@NotNull KpiPeriodStatus status) {
    }

    // ===== kỳ =====

    public record Progress(int total, int locked, int adjusted, int pmNotRated) {
    }

    public record PeriodResponse(String month, KpiPeriodStatus status, Instant openedAt, Instant ratingStartedAt,
                                 Instant reviewStartedAt, Instant lockedAt, Instant unlockedAt, String unlockReason,
                                 Instant computedAt, LocalDate lockDeadline, boolean timesheetLocked,
                                 boolean payrollSubmitted, Progress progress) {
    }

    public record DepartmentProgress(UUID departmentId, String departmentCode, String departmentName, int total,
                                     int locked, int pmNotRated) {
    }

    public record PeriodDetail(PeriodResponse period, List<DepartmentProgress> departments) {
    }

    public record ComputeResponse(String month, boolean periodLocked, int computed, int changed, int lockedSkipped) {
    }

    // ===== dòng KPI =====

    public record ReviewRow(UUID id, String month, UUID employeeId, String employeeCode, String employeeName,
                            UUID officeId, UUID departmentId, KpiReviewStatus status,
                            int taskMinutes, int onTimeMinutes, int noBaselineTasks, BigDecimal onTimeRatio,
                            BigDecimal onTimeScore, BigDecimal paidUnits, Integer standardDays,
                            BigDecimal attendanceRatio, BigDecimal attendanceScore, int ratingProjects,
                            int ratedProjects, BigDecimal ratingScore, boolean pmNotRated,
                            BigDecimal machineCoefficient, BigDecimal adjustedCoefficient, String adjustReason,
                            UUID adjustedById, String adjustedByName, Instant adjustedAt,
                            BigDecimal finalCoefficient, UUID lockedById, String lockedByName, Instant lockedAt,
                            Instant computedAt, boolean canAdjust, boolean canLock, boolean canUnlock) {
    }

    public record ReviewTaskView(UUID taskId, String taskKey, UUID projectId, String projectCode,
                                 Integer baselineMinutes, boolean noBaseline, LocalDate baselineDueDate,
                                 Instant completedAt, boolean onTime) {
    }

    public record ProjectRatingView(UUID projectId, String projectCode, String projectName, UUID raterId,
                                    String raterName, int rating, String note, Instant ratedAt) {
    }

    public record ReviewDetail(ReviewRow review, KpiPeriodStatus periodStatus, boolean timesheetLocked,
                               BigDecimal maxCoefficient, List<ReviewTaskView> tasks,
                               List<ProjectRatingView> ratings) {
    }

    // Màn "Duyệt KPI" của sếp trực tiếp: cấp dưới trực tiếp có dòng KPI trong tháng.
    public record TeamReviews(String month, KpiPeriodStatus periodStatus, boolean timesheetLocked,
                              LocalDate lockDeadline, BigDecimal maxCoefficient, List<ReviewRow> items) {
    }

    // Màn "KPI của tôi": chỉ có số và task khi dòng đã khóa.
    public record MyKpi(String month, KpiPeriodStatus periodStatus, KpiReviewStatus status, boolean visible,
                        LocalDate lockDeadline, ReviewRow review, List<ReviewTaskView> tasks) {
    }

    // ===== PM chấm =====

    public record RatingTarget(UUID employeeId, String employeeCode, String employeeName, int taskCount,
                               int doneMinutes, Integer rating, String note, Instant ratedAt, boolean locked) {
    }

    public record ProjectRatings(UUID projectId, String projectCode, String projectName, int total, int rated,
                                 List<RatingTarget> people) {
    }

    public record MyRatings(String month, KpiPeriodStatus periodStatus, boolean canRate,
                            List<ProjectRatings> projects) {
    }

    public record RatingResponse(UUID id, String month, UUID projectId, UUID employeeId, int rating, String note,
                                 Instant ratedAt) {
    }
}
