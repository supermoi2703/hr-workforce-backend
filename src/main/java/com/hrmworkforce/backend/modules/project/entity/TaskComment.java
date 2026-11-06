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
@Table(name = "work_item_comments")
public class TaskComment extends BaseEntity {

    @Column(name = "work_item_id", nullable = false, updatable = false)
    private UUID taskId;

    @Column(name = "author_employee_id", updatable = false)
    private UUID authorEmployeeId;

    @Column(name = "body", nullable = false, columnDefinition = "text")
    private String body;
}
