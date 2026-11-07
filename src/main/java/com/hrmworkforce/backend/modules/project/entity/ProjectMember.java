package com.hrmworkforce.backend.modules.project.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Một khoảng thời gian một người giữ một vai trò trong dự án. Một người có thể có nhiều dòng theo thời gian.
 */
@Getter
@Setter
@Entity
@Table(name = "project_members")
public class ProjectMember extends BaseEntity {

    @Column(name = "project_id", nullable = false, updatable = false)
    private UUID projectId;

    /** employees.id (không phải users.id). */
    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, updatable = false, length = 10)
    private ProjectRole role;

    /** % thời gian dành cho dự án; null với người quan sát. */
    @Column(name = "allocation_percent")
    private Integer allocationPercent;

    @Column(name = "from_date", nullable = false)
    private LocalDate fromDate;

    /** Ngày cuối cùng tham gia; null = chưa có ngày kết thúc. */
    @Column(name = "to_date")
    private LocalDate toDate;

    /** Có hiệu lực trong ngày {@code day}. */
    public boolean isEffectiveOn(LocalDate day) {
        return !fromDate.isAfter(day) && (toDate == null || !toDate.isBefore(day));
    }

    /** Chưa kết thúc tính tới ngày {@code today} (gồm cả người sẽ bắt đầu sau hôm nay). */
    public boolean isCurrentOn(LocalDate today) {
        return toDate == null || !toDate.isBefore(today);
    }
}
