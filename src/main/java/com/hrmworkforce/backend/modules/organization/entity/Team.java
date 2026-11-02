package com.hrmworkforce.backend.modules.organization.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.util.UUID;

/**
 * Team thuộc một phòng ban. Nhân viên có thể không thuộc team nào. Team khác dự án (dự án lấy người qua phân bổ).
 */
@Getter
@Setter
@Entity
@Table(name = "teams")
public class Team extends BaseEntity {

    @Column(name = "code", nullable = false, unique = true, length = 20)
    private String code;

    @Column(name = "name", nullable = false, length = 150)
    private String name;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "department_id", nullable = false)
    private Department department;

    /** employees.id của trưởng team; chưa có khóa ngoại (C4). */
    @Column(name = "lead_employee_id")
    private UUID leadEmployeeId;

    /** false = ngừng dùng (không xóa). */
    @Column(name = "active", nullable = false)
    private boolean active = true;
}
