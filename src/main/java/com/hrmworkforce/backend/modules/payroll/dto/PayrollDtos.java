package com.hrmworkforce.backend.modules.payroll.dto;

import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/*
 DTO kỳ lương và bảng lương. month là chuỗi yyyy-MM. Tổng quỹ (grossTotal, netTotal, totalGross, totalNet) chỉ có khi
 người gọi có phạm vi dữ liệu toàn công ty; ngược lại là null.
 */
public final class PayrollDtos {

    // Cỡ trang tối đa của bảng lương; yêu cầu lớn hơn thì kẹp về đây.
    public static final int MAX_PAGE_SIZE = 100;

    private PayrollDtos() {
    }

    public record SubmitRequest(String note) {
    }

    public record RevokeRequest(String reason) {
    }

    public record PeriodRow(String month, PayrollPeriodStatus status, long employees, BigDecimal grossTotal,
                            BigDecimal netTotal, Instant publishedAt, LocalDate complaintDeadline) {
    }

    public record StatusLogEntry(PayrollPeriodStatus from, PayrollPeriodStatus to, UUID actorUserId, String reason,
                                 Instant at) {
    }

    // action là gợi ý cho giao diện: LOCK, CALCULATE, SUBMIT, PUBLISH, REVOKE_APPROVAL, CLOSE.
    public record PeriodDetail(String month, PayrollPeriodStatus status, LocalDate startDate, LocalDate endDate,
                               Instant lockedAt, UUID lockedBy, Instant calculatedAt, UUID calculatedBy,
                               Instant submittedAt, UUID submittedBy, UUID approvalRequestId, Instant approvedAt,
                               UUID approvedBy, Instant publishedAt, UUID publishedBy, LocalDate complaintDeadline,
                               Instant closedAt, UUID closedBy, boolean pendingApproval, long employees,
                               List<StatusLogEntry> statusLog, List<String> nextActions) {
    }

    public record CalculateResponse(String month, PayrollPeriodStatus status, int payslips, int warnings, int errors,
                                    int skippedWithoutContract, BigDecimal totalGross, BigDecimal totalNet) {
    }

    // w = paidDays, n = standardDays.
    public record PayslipRow(UUID employeeId, String employeeCode, String fullName, UUID officeId,
                             String contractType, BigDecimal w, BigDecimal n, BigDecimal blockA, BigDecimal blockB,
                             BigDecimal adjust, BigDecimal gross, BigDecimal si, BigDecimal pit, BigDecimal net,
                             boolean nonDeductible, List<String> warnings) {
    }

    public record SheetTotals(long lines, BigDecimal gross, BigDecimal si, BigDecimal pit, BigDecimal net) {
    }

    public record SheetResponse(PageResponse<PayslipRow> payslips, SheetTotals totals) {
    }

    public record PayslipLineView(String code, String name, String group, BigDecimal baseAmount, BigDecimal rate,
                                  BigDecimal amount, String explanation) {
    }

    public record PayslipDetail(String month, UUID employeeId, String employeeCode, String fullName, UUID officeId,
                                String contractType, BigDecimal standardDays, BigDecimal paidDays,
                                BigDecimal baseSalary, BigDecimal lunchAllowance, BigDecimal otherAllowance,
                                BigDecimal performanceSalary, BigDecimal insuranceSalary, int dependents,
                                BigDecimal kpiCoefficient, BigDecimal otHoursNormal, BigDecimal otHoursWeeklyOff,
                                BigDecimal otHoursHoliday, BigDecimal blockA, BigDecimal blockB, BigDecimal adjust,
                                BigDecimal gross, BigDecimal si, BigDecimal taxableIncome, BigDecimal assessableIncome,
                                BigDecimal pit, BigDecimal net, boolean nonDeductible, List<String> warnings,
                                Instant calculatedAt, List<PayslipLineView> lines) {
    }
}
