package com.hrmworkforce.backend.modules.project.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.project.enums.TaskPriority;
import com.hrmworkforce.backend.modules.project.enums.TaskStatus;
import com.hrmworkforce.backend.modules.project.enums.TaskType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "work_items")
public class Task extends BaseEntity {

    @Column(name = "project_id", nullable = false, updatable = false)
    private UUID projectId;

    @Column(name = "number", nullable = false, updatable = false)
    private int number;

    @Column(name = "task_key", nullable = false, updatable = false, length = 24)
    private String taskKey;

    @Column(name = "parent_id")
    private UUID parentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 10)
    private TaskType type = TaskType.TASK;

    // Việc chung của dự án (họp, đào tạo, hỗ trợ): không có người làm, ai trong dự án cũng log được.
    @Column(name = "is_common", nullable = false)
    private boolean common;

    @Column(name = "title", nullable = false, length = 300)
    private String title;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 15)
    private TaskStatus status = TaskStatus.TODO;

    @Enumerated(EnumType.STRING)
    @Column(name = "priority", nullable = false, length = 10)
    private TaskPriority priority = TaskPriority.MEDIUM;

    @Column(name = "assignee_employee_id")
    private UUID assigneeEmployeeId;

    @Column(name = "reporter_employee_id")
    private UUID reporterEmployeeId;

    @Column(name = "sprint_id")
    private UUID sprintId;

    @Column(name = "due_date")
    private LocalDate dueDate;

    // Ngày bắt đầu dự kiến. Thiếu thì lấy theo sprint khi đọc (TaskSchedule), không ghi vào đây.
    @Column(name = "planned_start_date")
    private LocalDate plannedStartDate;

    @Column(name = "work_category_id")
    private UUID workCategoryId;

    @Column(name = "estimate_minutes")
    private Integer estimateMinutes;

    @Column(name = "remaining_minutes")
    private Integer remainingMinutes;

    @Column(name = "logged_minutes", nullable = false)
    private int loggedMinutes;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    // Mốc cho KPI: chụp lần đầu sang IN_PROGRESS, chụp lại khi đổi người làm, sau đó chỉ PM sửa (có lý do).
    @Column(name = "baseline_estimate_minutes")
    private Integer baselineEstimateMinutes;

    @Column(name = "baseline_due_date")
    private LocalDate baselineDueDate;

    @Column(name = "baseline_set_at")
    private Instant baselineSetAt;

    public int remaining() {
        return remainingMinutes == null ? 0 : remainingMinutes;
    }
}
