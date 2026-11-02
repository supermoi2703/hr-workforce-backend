package com.hrmworkforce.backend.modules.leave.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.leave.enums.BalanceEntryKind;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

// Một bút toán sổ phép năm. Chỉ ghi thêm; số dư của một năm = tổng days.
@Getter
@Setter
@Entity
@Table(name = "leave_balance_entries")
public class LeaveBalanceEntry extends BaseEntity {

    @Column(name = "employee_id", nullable = false)
    private UUID employeeId;

    @Column(name = "leave_year", nullable = false)
    private int leaveYear;

    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 20)
    private BalanceEntryKind kind;

    @Column(name = "days", nullable = false)
    private BigDecimal days;

    @Column(name = "request_id")
    private UUID requestId;

    @Column(name = "period")
    private LocalDate period;

    @Column(name = "note", length = 255)
    private String note;
}
