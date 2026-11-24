package com.hrmworkforce.backend.modules.kpi.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.kpi.enums.KpiReviewStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/*
 KPI một người trong một tháng (ot-kpi.md mục 2.2-2.4). Phần máy (ba thành phần, machineCoefficient) do
 KpiComputeService ghi bằng câu lệnh upsert, chỉ khi dòng chưa LOCKED. Phần sếp trực tiếp (adjusted*, locked*) do
 bước K3 ghi qua entity này, có optimistic lock (version). Thành phần null = thiếu, trọng số được chia lại.
 */
@Getter
@Setter
@Entity
@Table(name = "kpi_reviews")
public class KpiReview extends BaseEntity {

    @Column(name = "period_id", nullable = false)
    private UUID periodId;

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Column(name = "office_id")
    private UUID officeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 10)
    private KpiReviewStatus status;

    @Column(name = "task_minutes", nullable = false)
    private int taskMinutes;

    @Column(name = "on_time_minutes", nullable = false)
    private int onTimeMinutes;

    @Column(name = "no_baseline_tasks", nullable = false)
    private int noBaselineTasks;

    @Column(name = "on_time_ratio", precision = 7, scale = 4)
    private BigDecimal onTimeRatio;

    @Column(name = "on_time_score", precision = 7, scale = 4)
    private BigDecimal onTimeScore;

    @Column(name = "paid_units", precision = 6, scale = 1)
    private BigDecimal paidUnits;

    @Column(name = "standard_days")
    private Integer standardDays;

    @Column(name = "attendance_ratio", precision = 7, scale = 4)
    private BigDecimal attendanceRatio;

    @Column(name = "attendance_score", precision = 7, scale = 4)
    private BigDecimal attendanceScore;

    @Column(name = "rating_projects", nullable = false)
    private int ratingProjects;

    @Column(name = "rated_projects", nullable = false)
    private int ratedProjects;

    @Column(name = "rating_score", precision = 7, scale = 4)
    private BigDecimal ratingScore;

    @Column(name = "machine_coefficient", precision = 5, scale = 3)
    private BigDecimal machineCoefficient;

    @Column(name = "computed_at")
    private Instant computedAt;

    @Column(name = "adjusted_coefficient", precision = 5, scale = 3)
    private BigDecimal adjustedCoefficient;

    @Column(name = "adjust_reason", length = 500)
    private String adjustReason;

    @Column(name = "adjusted_by_employee_id")
    private UUID adjustedByEmployeeId;

    @Column(name = "adjusted_at")
    private Instant adjustedAt;

    @Column(name = "locked_by_employee_id")
    private UUID lockedByEmployeeId;

    @Column(name = "locked_at")
    private Instant lockedAt;

    // Hệ số cuối: số sếp sửa nếu có, không thì số máy.
    public BigDecimal finalCoefficient() {
        return adjustedCoefficient != null ? adjustedCoefficient : machineCoefficient;
    }
}
