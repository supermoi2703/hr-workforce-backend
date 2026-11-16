package com.hrmworkforce.backend.modules.payroll.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollInputCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/*
 Khoản HR nhập trong kỳ (bảng payroll_inputs). Không ghi đè: sửa tạo dòng mới và đánh dấu dòng cũ (is_current = false,
 superseded_by); xóa mềm đặt is_current = false kèm deleted_*. amount cho khoản tiền, quantity cho giờ OT / hệ số KPI.
 */
@Getter
@Setter
@Entity
@Table(name = "payroll_inputs")
public class PayrollInput extends BaseEntity {

    @Column(name = "period_id", nullable = false, updatable = false)
    private UUID periodId;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Enumerated(EnumType.STRING)
    @Column(name = "code", nullable = false, length = 30, updatable = false)
    private PayrollInputCode code;

    @Column(name = "amount", precision = 15, scale = 0, updatable = false)
    private BigDecimal amount;

    @Column(name = "quantity", precision = 10, scale = 4, updatable = false)
    private BigDecimal quantity;

    @Column(name = "reason", nullable = false, length = 1000, updatable = false)
    private String reason;

    @Column(name = "adjust_source_period_id", updatable = false)
    private UUID adjustSourcePeriodId;

    @Column(name = "is_current", nullable = false)
    private boolean current = true;

    @Column(name = "superseded_by")
    private UUID supersededBy;

    @Column(name = "deleted_at")
    private Instant deletedAt;

    @Column(name = "deleted_by")
    private UUID deletedBy;

    @Column(name = "delete_reason", length = 1000)
    private String deleteReason;
}
