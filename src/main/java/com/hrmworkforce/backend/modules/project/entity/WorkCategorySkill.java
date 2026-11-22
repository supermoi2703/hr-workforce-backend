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
@Table(name = "work_category_skills")
public class WorkCategorySkill extends BaseEntity {

    @Column(name = "work_category_id", nullable = false, updatable = false)
    private UUID workCategoryId;

    @Column(name = "skill_id", nullable = false, updatable = false)
    private UUID skillId;

    @Column(name = "min_level", nullable = false)
    private int minLevel;
}
