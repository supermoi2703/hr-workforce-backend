package com.hrmworkforce.backend.modules.skill.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.skill.enums.SkillCategory;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Một kỹ năng trong danh mục (HR quản lý). Nhân viên chỉ chọn từ danh mục, không gõ tự do.
 */
@Getter
@Setter
@Entity
@Table(name = "skills")
public class Skill extends BaseEntity {

    @Column(name = "code", nullable = false, unique = true, length = 50)
    private String code;

    @Column(name = "name", nullable = false, length = 100)
    private String name;

    @Enumerated(EnumType.STRING)
    @Column(name = "category", nullable = false, length = 30)
    private SkillCategory category;

    @Column(name = "description", length = 500)
    private String description;

    /** false = ngừng dùng: không cho khai mới, dữ liệu đã khai giữ nguyên. */
    @Column(name = "active", nullable = false)
    private boolean active = true;
}
