package com.hrmworkforce.backend.modules.skill.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Kỹ năng của một nhân viên. Lưu hai mức: nhân viên tự khai ({@code selfLevel}) và quản lý chốt
 * ({@code confirmedLevel}); mức dùng để tìm người là {@link #effectiveLevel()}.
 */
@Getter
@Setter
@Entity
@Table(name = "employee_skills")
public class EmployeeSkill extends BaseEntity {

    /** employees.id (không phải users.id). */
    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "skill_id", nullable = false, updatable = false)
    private Skill skill;

    /** null = nhân viên chưa tự khai (quản lý thêm hộ). */
    @Column(name = "self_level")
    private Integer selfLevel;

    /** null = chưa xác nhận. */
    @Column(name = "confirmed_level")
    private Integer confirmedLevel;

    @Column(name = "years_experience", precision = 4, scale = 1)
    private BigDecimal yearsExperience;

    @Column(name = "note", length = 500)
    private String note;

    /** null khi chưa xác nhận, hoặc người xác nhận là Admin chưa gắn hồ sơ nhân viên. */
    @Column(name = "confirmed_by_employee_id")
    private UUID confirmedByEmployeeId;

    @Column(name = "confirmed_at")
    private Instant confirmedAt;

    /** Ghi chú của người xác nhận (bắt buộc khi chốt mức khác mức tự khai); null khi chưa xác nhận. */
    @Column(name = "confirmed_note", length = 500)
    private String confirmedNote;

    public boolean isConfirmed() {
        return confirmedLevel != null;
    }

    /** Mức quản lý đã chốt nếu có, không thì mức tự khai. */
    public int effectiveLevel() {
        return confirmedLevel != null ? confirmedLevel : selfLevel;
    }

    public void confirm(int level, UUID byEmployeeId, Instant at, String note) {
        this.confirmedLevel = level;
        this.confirmedByEmployeeId = byEmployeeId;
        this.confirmedAt = at;
        this.confirmedNote = note;
    }

    public void clearConfirmation() {
        this.confirmedLevel = null;
        this.confirmedByEmployeeId = null;
        this.confirmedAt = null;
        this.confirmedNote = null;
    }
}
