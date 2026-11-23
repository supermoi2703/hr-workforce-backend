package com.hrmworkforce.backend.modules.payroll.dto;

import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.payroll.enums.FeedbackDecision;
import com.hrmworkforce.backend.modules.payroll.enums.FeedbackKind;
import com.hrmworkforce.backend.modules.payroll.enums.FeedbackStatus;
import com.hrmworkforce.backend.modules.payroll.enums.PayrollPeriodStatus;
import com.hrmworkforce.backend.modules.payroll.enums.PayslipAckStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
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
                                 Instant at, String actorName) {
    }

    // Các trường *Name là tên hiển thị của userId tương ứng (null nếu không tra được), thêm sau cùng để FE cũ vẫn chạy.
    // action là gợi ý cho giao diện: LOCK, CALCULATE, SUBMIT, PUBLISH, REVOKE_APPROVAL, CLOSE.
    public record PeriodDetail(String month, PayrollPeriodStatus status, LocalDate startDate, LocalDate endDate,
                               Instant lockedAt, UUID lockedBy, Instant calculatedAt, UUID calculatedBy,
                               Instant submittedAt, UUID submittedBy, UUID approvalRequestId, Instant approvedAt,
                               UUID approvedBy, Instant publishedAt, UUID publishedBy, LocalDate complaintDeadline,
                               Instant closedAt, UUID closedBy, boolean pendingApproval, long employees,
                               List<StatusLogEntry> statusLog, List<String> nextActions, String lockedByName,
                               String calculatedByName, String submittedByName, String approvedByName,
                               String publishedByName, String closedByName) {
    }

    public record CalculateResponse(String month, PayrollPeriodStatus status, int payslips, int warnings, int errors,
                                    int skippedWithoutContract, BigDecimal totalGross, BigDecimal totalNet) {
    }

    // w = paidDays, n = standardDays.
    public record PayslipRow(UUID employeeId, String employeeCode, String fullName, UUID officeId,
                             String contractType, BigDecimal w, BigDecimal n, BigDecimal blockA, BigDecimal blockB,
                             BigDecimal adjust, BigDecimal gross, BigDecimal si, BigDecimal pit, BigDecimal net,
                             boolean nonDeductible, List<WarningView> warnings, String officeName) {
    }

    /*
     Cảnh báo phiếu: code ổn định, params là tham số để giao diện dịch. Phiếu cũ lưu câu chữ thì code = LEGACY,
     params null và text là câu gốc. Phiếu mới có text null.
     */
    public record WarningView(String code, Map<String, Object> params, String text) {
    }

    // Mục của hộp kiểm tra: count là số người (hoặc đơn vị) bị ảnh hưởng, params null nếu không cần.
    public record CheckItem(String code, long count, Map<String, Object> params) {
    }

    public record ChecksResponse(String step, List<CheckItem> blockers, List<CheckItem> warnings) {
    }

    // Trang người duyệt (M-L5). prevTotals null khi kỳ tháng trước không có phiếu; prevNet null khi không có số so sánh.
    public record ApprovalTotals(long employees, BigDecimal gross, BigDecimal si, BigDecimal pit, BigDecimal net) {
    }

    public record OfficeSummary(UUID officeId, String officeName, long employees, BigDecimal net,
                                BigDecimal prevNet) {
    }

    public record WarningSummary(String code, long count) {
    }

    // amount null với khoản tính theo giờ hoặc hệ số (OT, KPI_COEFFICIENT).
    public record InputSummary(String code, long lines, BigDecimal amount) {
    }

    public record ApprovalSummaryResponse(String month, PayrollPeriodStatus status, ApprovalTotals totals,
                                          ApprovalTotals prevTotals, List<OfficeSummary> byOffice,
                                          List<WarningSummary> warnings, List<InputSummary> inputsSummary,
                                          UUID submittedBy, String submittedByName, Instant submittedAt, String note,
                                          UUID approvalRequestId, boolean canDecide) {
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
                                BigDecimal otHoursHoliday, BigDecimal otHoursNightNormal,
                                BigDecimal otHoursNightWeeklyOff, BigDecimal otHoursNightHoliday, BigDecimal blockA, BigDecimal blockB, BigDecimal adjust,
                                BigDecimal gross, BigDecimal si, BigDecimal taxableIncome, BigDecimal assessableIncome,
                                BigDecimal pit, BigDecimal net, boolean nonDeductible, List<WarningView> warnings,
                                Instant calculatedAt, List<PayslipLineView> lines, String officeName) {
    }

    // ===== phiếu của tôi, phản hồi, thắc mắc (D4) =====

    public record MyPeriod(String month, PayrollPeriodStatus status, Instant publishedAt, LocalDate complaintDeadline,
                           PayslipAckStatus ackStatus) {
    }

    public record FeedbackView(FeedbackKind kind, String note, FeedbackStatus status, FeedbackDecision decision,
                               String decisionReason, Instant handledAt) {
    }

    // canRespond: kỳ PUBLISHED, hôm nay không quá hạn thắc mắc, chưa phản hồi.
    public record MyPayslip(PayslipDetail payslip, PayrollPeriodStatus periodStatus, LocalDate complaintDeadline,
                            PayslipAckStatus ackStatus, FeedbackView feedback, boolean canRespond) {
    }

    public record FeedbackRequest(FeedbackKind kind, String note) {
    }

    public record ComplaintView(UUID id, String month, UUID employeeId, String employeeCode, String fullName,
                                String note, Instant createdAt, FeedbackStatus status, FeedbackDecision decision,
                                String decisionReason, Instant handledAt, UUID adjustInputId) {
    }

    public record ResolveRequest(FeedbackDecision decision, String reason, BigDecimal adjustAmount,
                                 String targetMonth) {
    }
}
