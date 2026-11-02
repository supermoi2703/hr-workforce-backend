package com.hrmworkforce.backend.modules.organization.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

/**
 * Chức danh, không kèm cấp bậc ("Developer", không phải "Developer Senior"). Cấp bậc là employees.level.
 */
@Getter
@Setter
@Entity
@Table(name = "positions")
public class Position extends BaseEntity {

    @Column(name = "code", nullable = false, unique = true, length = 20)
    private String code;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    /** false = ngừng dùng (không xóa). */
    @Column(name = "active", nullable = false)
    private boolean active = true;
}
