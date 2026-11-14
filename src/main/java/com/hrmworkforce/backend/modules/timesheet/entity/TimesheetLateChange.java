package com.hrmworkforce.backend.modules.timesheet.entity;

import com.hrmworkforce.backend.modules.timesheet.enums.LateChangeSource;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.UuidGenerator;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/*
 Cờ thay đổi muộn: việc xảy ra sau khi kỳ chứa work_date đã LOCKED, để lương tạo khoản ADJUST kỳ sau (bảng
 timesheet_late_changes). Chỉ thêm; lương gán consumed_payroll_period bằng SQL khi dùng.
 */
@Getter
@Entity
@Immutable
@Table(name = "timesheet_late_changes")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class TimesheetLateChange {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Column(name = "work_date", nullable = false, updatable = false)
    private LocalDate workDate;

    @Column(name = "period_id", nullable = false, updatable = false)
    private UUID periodId;

    @Enumerated(EnumType.STRING)
    @Column(name = "source", nullable = false, length = 30, updatable = false)
    private LateChangeSource source;

    @Column(name = "ref_type", length = 40, updatable = false)
    private String refType;

    @Column(name = "ref_id", updatable = false)
    private UUID refId;

    @Column(name = "proposed_paid_units", updatable = false)
    private BigDecimal proposedPaidUnits;

    @Column(name = "reason", nullable = false, length = 1000, updatable = false)
    private String reason;

    @Column(name = "created_by", updatable = false)
    private UUID createdBy;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "consumed_payroll_period", updatable = false)
    private LocalDate consumedPayrollPeriod;
}
