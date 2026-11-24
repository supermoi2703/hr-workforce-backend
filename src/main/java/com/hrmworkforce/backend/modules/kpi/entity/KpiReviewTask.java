package com.hrmworkforce.backend.modules.kpi.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/*
 Bản chụp một task đã tính vào KPI của một người trong tháng (từ TaskQueryService.kpiTasksOf). Chỉ để giải thích
 KPI ở màn "KPI của tôi" và màn sếp duyệt; tính lại tháng chưa khóa thì thay cả danh sách.
 */
@Getter
@Setter
@Entity
@Table(name = "kpi_review_tasks")
public class KpiReviewTask extends BaseEntity {

    @Column(name = "review_id", nullable = false)
    private UUID reviewId;

    @Column(name = "task_id", nullable = false)
    private UUID taskId;

    @Column(name = "task_key", length = 24)
    private String taskKey;

    @Column(name = "project_id", nullable = false)
    private UUID projectId;

    @Column(name = "baseline_minutes")
    private Integer baselineMinutes;

    @Column(name = "no_baseline", nullable = false)
    private boolean noBaseline;

    @Column(name = "baseline_due_date", nullable = false)
    private LocalDate baselineDueDate;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Column(name = "on_time", nullable = false)
    private boolean onTime;
}
