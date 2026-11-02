package com.hrmworkforce.backend.modules.organization.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.organization.enums.OrgUnitType;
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
 * Một khoảng thời gian một người làm trưởng phòng / trưởng team. Ghi khi gán qua API; người đang giữ vẫn đọc ở
 * {@code departments.head_employee_id} / {@code teams.lead_employee_id}.
 */
@Getter
@Setter
@Entity
@Table(name = "org_unit_head_history")
public class OrgUnitHeadHistory extends BaseEntity {

    @Enumerated(EnumType.STRING)
    @Column(name = "unit_type", nullable = false, length = 20)
    private OrgUnitType unitType;

    /** departments.id hoặc teams.id, theo unitType. */
    @Column(name = "unit_id", nullable = false)
    private UUID unitId;

    /** employees.id; chưa có khóa ngoại (C4). */
    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Column(name = "valid_from", nullable = false)
    private LocalDate validFrom;

    /** Ngày cuối cùng còn giữ (tính cả ngày đó); null = đang giữ. */
    @Column(name = "valid_to")
    private LocalDate validTo;
}
