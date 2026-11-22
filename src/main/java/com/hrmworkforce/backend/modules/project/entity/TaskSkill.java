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
@Table(name = "work_item_skills")
public class TaskSkill extends BaseEntity {

    @Column(name = "work_item_id", nullable = false, updatable = false)
    private UUID taskId;

    @Column(name = "skill_id", nullable = false, updatable = false)
    private UUID skillId;

    // Mức tối thiểu 1–5; null = chỉ cần có kỹ năng (việc tạo trước khi có mức)
    @Column(name = "min_level")
    private Integer minLevel;
}
