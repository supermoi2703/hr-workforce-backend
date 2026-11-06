package com.hrmworkforce.backend.modules.project.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

@Getter
@Setter
@Entity
@Table(name = "task_links")
public class TaskLink extends BaseEntity {

    @Column(name = "blocker_task_id", nullable = false, updatable = false)
    private UUID blockerTaskId;

    @Column(name = "blocked_task_id", nullable = false, updatable = false)
    private UUID blockedTaskId;
}
