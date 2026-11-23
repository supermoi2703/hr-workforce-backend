package com.hrmworkforce.backend.modules.payroll.entity;

import com.hrmworkforce.backend.common.entity.BaseEntity;
import com.hrmworkforce.backend.modules.payroll.enums.PayslipAckStatus;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/*
 Phiếu lương của một nhân viên trong một kỳ (bảng payslips, duy nhất (kỳ, nhân viên)). Chứa snapshot lúc tính (N, W,
 lương, người phụ thuộc, tham số đã resolve, khoản nhập) và các tổng; các dòng chi tiết ở PayslipLine. Do bước tính
 lương ghi (thay toàn bộ phiếu của kỳ trong một giao dịch).
 */
@Getter
@Setter
@Entity
@Table(name = "payslips")
public class Payslip extends BaseEntity {

    @Column(name = "period_id", nullable = false, updatable = false)
    private UUID periodId;

    @Column(name = "employee_id", nullable = false, updatable = false)
    private UUID employeeId;

    @Column(name = "office_id")
    private UUID officeId;

    @Column(name = "contract_type", length = 30)
    private String contractType;

    @Column(name = "standard_days", nullable = false, precision = 5, scale = 2)
    private BigDecimal standardDays;

    @Column(name = "paid_days", nullable = false, precision = 6, scale = 1)
    private BigDecimal paidDays;

    @Column(name = "base_salary", nullable = false, precision = 15, scale = 0)
    private BigDecimal baseSalary = BigDecimal.ZERO;

    @Column(name = "lunch_allowance", nullable = false, precision = 15, scale = 0)
    private BigDecimal lunchAllowance = BigDecimal.ZERO;

    @Column(name = "other_allowance", nullable = false, precision = 15, scale = 0)
    private BigDecimal otherAllowance = BigDecimal.ZERO;

    @Column(name = "performance_salary", nullable = false, precision = 15, scale = 0)
    private BigDecimal performanceSalary = BigDecimal.ZERO;

    @Column(name = "insurance_salary", nullable = false, precision = 15, scale = 0)
    private BigDecimal insuranceSalary = BigDecimal.ZERO;

    @Column(name = "dependents", nullable = false)
    private int dependents;

    @Column(name = "kpi_coefficient", precision = 7, scale = 4)
    private BigDecimal kpiCoefficient;

    @Column(name = "ot_hours_normal", nullable = false, precision = 7, scale = 2)
    private BigDecimal otHoursNormal = BigDecimal.ZERO;

    @Column(name = "ot_hours_weekly_off", nullable = false, precision = 7, scale = 2)
    private BigDecimal otHoursWeeklyOff = BigDecimal.ZERO;

    @Column(name = "ot_hours_holiday", nullable = false, precision = 7, scale = 2)
    private BigDecimal otHoursHoliday = BigDecimal.ZERO;

    @Column(name = "ot_hours_night_normal", nullable = false, precision = 7, scale = 2)
    private BigDecimal otHoursNightNormal = BigDecimal.ZERO;

    @Column(name = "ot_hours_night_weekly_off", nullable = false, precision = 7, scale = 2)
    private BigDecimal otHoursNightWeeklyOff = BigDecimal.ZERO;

    @Column(name = "ot_hours_night_holiday", nullable = false, precision = 7, scale = 2)
    private BigDecimal otHoursNightHoliday = BigDecimal.ZERO;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "salary_segments", nullable = false, columnDefinition = "jsonb")
    private String salarySegments = "[]";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "params", nullable = false, columnDefinition = "jsonb")
    private String params = "{}";

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "inputs_snapshot", nullable = false, columnDefinition = "jsonb")
    private String inputsSnapshot = "[]";

    @Column(name = "block_a", nullable = false, precision = 15, scale = 0)
    private BigDecimal blockA = BigDecimal.ZERO;

    @Column(name = "block_b", nullable = false, precision = 15, scale = 0)
    private BigDecimal blockB = BigDecimal.ZERO;

    @Column(name = "adjust_total", nullable = false, precision = 15, scale = 0)
    private BigDecimal adjustTotal = BigDecimal.ZERO;

    @Column(name = "gross", nullable = false, precision = 15, scale = 0)
    private BigDecimal gross = BigDecimal.ZERO;

    @Column(name = "si_employee", nullable = false, precision = 15, scale = 0)
    private BigDecimal siEmployee = BigDecimal.ZERO;

    @Column(name = "taxable_income", nullable = false, precision = 15, scale = 0)
    private BigDecimal taxableIncome = BigDecimal.ZERO;

    @Column(name = "assessable_income", nullable = false, precision = 15, scale = 0)
    private BigDecimal assessableIncome = BigDecimal.ZERO;

    @Column(name = "pit", nullable = false, precision = 15, scale = 0)
    private BigDecimal pit = BigDecimal.ZERO;

    @Column(name = "net", nullable = false, precision = 15, scale = 0)
    private BigDecimal net = BigDecimal.ZERO;

    @Column(name = "non_deductible", nullable = false)
    private boolean nonDeductible;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "warnings", nullable = false, columnDefinition = "jsonb")
    private String warnings = "[]";

    @Enumerated(EnumType.STRING)
    @Column(name = "ack_status", nullable = false, length = 10)
    private PayslipAckStatus ackStatus = PayslipAckStatus.PENDING;

    @Column(name = "ack_at")
    private Instant ackAt;

    @Column(name = "calculated_at", nullable = false)
    private Instant calculatedAt;
}
