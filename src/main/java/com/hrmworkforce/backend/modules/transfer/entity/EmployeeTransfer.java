package com.hrmworkforce.backend.modules.transfer.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.transfer.enums.TransferStatus;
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
 * Đề xuất điều chuyển và lịch sử công tác. from_* là ảnh chụp lúc tạo; to_* là trạng thái đích đầy đủ (đơn vị không đổi
 * thì bằng from_*).
 */
@Getter
@Setter
@Entity
@Table(name = "employee_transfers")
public class EmployeeTransfer extends BaseEntity {

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Column(name = "from_office_id", nullable = false)
    private UUID fromOfficeId;

    @Column(name = "from_department_id", nullable = false)
    private UUID fromDepartmentId;

    @Column(name = "from_team_id")
    private UUID fromTeamId;

    @Column(name = "from_position_id", nullable = false)
    private UUID fromPositionId;

    @Column(name = "to_office_id", nullable = false)
    private UUID toOfficeId;

    @Column(name = "to_department_id", nullable = false)
    private UUID toDepartmentId;

    @Column(name = "to_team_id")
    private UUID toTeamId;

    @Column(name = "to_position_id", nullable = false)
    private UUID toPositionId;

    @Column(name = "effective_date", nullable = false)
    private LocalDate effectiveDate;

    @Column(name = "reason", nullable = false, length = 500)
    private String reason;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private TransferStatus status;

    /** Ngày hồ sơ thực sự đổi (job chạy muộn thì sau effective_date). */
    @Column(name = "applied_on")
    private LocalDate appliedOn;

    /** Lý do hủy: chữ HR nhập, hoặc mã hệ thống (EMPLOYEE_TERMINATED, ORG_UNIT_UNAVAILABLE). */
    @Column(name = "cancel_reason", length = 500)
    private String cancelReason;
}
