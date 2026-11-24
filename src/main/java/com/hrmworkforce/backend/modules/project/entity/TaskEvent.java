package com.hrmworkforce.backend.modules.project.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.project.enums.TaskEventKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.Instant;
import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "work_item_history")
public class TaskEvent extends BaseEntity {

    @Column(name = "work_item_id", nullable = false, updatable = false)
    private UUID taskId;

    @Column(name = "project_id", nullable = false, updatable = false)
    private UUID projectId;

    @Column(name = "actor_employee_id", updatable = false)
    private UUID actorEmployeeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, updatable = false, length = 20)
    private TaskEventKind kind;

    @Column(name = "from_value", updatable = false, length = 100)
    private String fromValue;

    @Column(name = "to_value", updatable = false, length = 100)
    private String toValue;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    // Lý do PM sửa mốc, hoặc "reassigned" khi chụp lại mốc vì đổi người.
    @Column(name = "note", updatable = false, length = 500)
    private String note;
}
