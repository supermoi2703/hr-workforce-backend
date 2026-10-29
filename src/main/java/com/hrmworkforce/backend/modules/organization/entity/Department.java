package com.hrmworkforce.backend.modules.organization.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

/**
 * Phòng ban, dùng chung cho mọi văn phòng. Không có cấp khối: "trưởng khối" = trưởng phòng.
 * Tối đa một phòng là Ban Giám đốc ({@link #executive}): trưởng của nó là quản lý của trưởng các phòng khác.
 */
@Getter
@Setter
@Entity
@Table(name = "departments")
public class Department extends BaseEntity {

    @Column(name = "code", nullable = false, unique = true, length = 20)
    private String code;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    /** employees.id của trưởng phòng; chưa có khóa ngoại (C4). */
    @Column(name = "head_employee_id")
    private UUID headEmployeeId;

    /** true = Ban Giám đốc (cấp cao nhất). DB bảo đảm tối đa một phòng. */
    @Column(name = "is_executive", nullable = false)
    private boolean executive;

    /** false = ngừng dùng (không xóa). */
    @Column(name = "active", nullable = false)
    private boolean active = true;
}
