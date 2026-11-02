package com.hrmworkforce.backend.modules.leave.dto;

import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.leave.entity.LeaveBalanceEntry;
import com.hrmworkforce.backend.modules.leave.entity.LeaveRequest;
import com.hrmworkforce.backend.modules.leave.entity.LeaveType;
import com.hrmworkforce.backend.modules.leave.enums.BalanceEntryKind;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.leave.enums.LeaveRequestStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class LeaveDtos {

    private LeaveDtos() {
    }

    public record LeaveTypeResponse(String code, String name, boolean paid, boolean deductsBalance,
                                    boolean noticeRequired, boolean backdateAllowed, BigDecimal maxDaysPerRequest) {

        public static LeaveTypeResponse of(LeaveType type) {
            return new LeaveTypeResponse(type.getCode(), type.getName(), type.isPaid(), type.isDeductsBalance(),
                    type.isNoticeRequired(), type.isBackdateAllowed(), type.getMaxDaysPerRequest());
        }
    }

    // Bản nháp để xem trước (chưa cần lý do). Nửa ngày (MORNING / AFTERNOON) thì startDate = endDate.
    public record LeaveDraft(@NotBlank String leaveType, @NotNull LocalDate startDate, @NotNull LocalDate endDate,
                             @NotNull LeavePart part) {
    }

    public record LeaveRequestCreate(@NotBlank String leaveType, @NotNull LocalDate startDate,
                                     @NotNull LocalDate endDate, @NotNull LeavePart part,
                                     @NotBlank @Size(max = 500) String reason) {

        public LeaveDraft draft() {
            return new LeaveDraft(leaveType, startDate, endDate, part);
        }
    }

    public record ReasonRequest(@Size(max = 500) String reason) {
    }

    public record CancelLeaveRequest(@NotBlank @Size(max = 500) String reason) {
    }

    /*
     Kết quả xem trước một đơn: số ngày thực, có bị đánh dấu gấp không, số dư trước / sau, có thêm bước HR không.
     problem = mã lỗi sẽ gặp nếu gửi (null = gửi được). balance* chỉ có với loại trừ quỹ phép năm.
     onTimeDeadline = ngày muộn nhất gửi mà không bị đánh dấu gấp (null nếu loại nghỉ không cần báo trước).
     */
    public record LeavePreview(String leaveType, LocalDate startDate, LocalDate endDate, LeavePart part,
                               BigDecimal days, List<LocalDate> workingDays, boolean shortNotice, int minNoticeDays,
                               LocalDate onTimeDeadline, boolean backdated, boolean needsHrStep,
                               BigDecimal balanceAvailable, BigDecimal balanceAfter, String problem) {
    }

    public record LeaveRequestResponse(UUID id, UUID employeeId, String employeeCode, String employeeName,
                                       String leaveType, LocalDate startDate, LocalDate endDate, LeavePart part,
                                       BigDecimal days, String reason, boolean shortNotice,
                                       LeaveRequestStatus status, ApprovalStatus cancelStatus, String cancelReason,
                                       Instant createdAt, Instant decidedAt) {

        public static LeaveRequestResponse of(LeaveRequest r, String employeeCode, String employeeName) {
            return new LeaveRequestResponse(r.getId(), r.getEmployeeId(), employeeCode, employeeName,
                    r.getLeaveTypeCode(), r.getStartDate(), r.getEndDate(), r.getPart(), r.getDays(), r.getReason(),
                    r.isShortNotice(), r.getStatus(), r.getCancelStatus(), r.getCancelReason(), r.getCreatedAt(),
                    r.getDecidedAt());
        }
    }

    // Một đơn kèm yêu cầu duyệt (đơn nghỉ và yêu cầu hủy gần nhất) để hiện bước đang chờ, người duyệt.
    public record LeaveRequestDetail(LeaveRequestResponse request, ApprovalSummary approval,
                                     ApprovalSummary cancelApproval) {
    }

    public record BalanceEntryResponse(BalanceEntryKind kind, BigDecimal days, LocalDate period, UUID requestId,
                                       String note, Instant createdAt) {

        public static BalanceEntryResponse of(LeaveBalanceEntry e) {
            return new BalanceEntryResponse(e.getKind(), e.getDays(), e.getPeriod(), e.getRequestId(), e.getNote(),
                    e.getCreatedAt());
        }
    }

    /*
     Số dư phép năm của một năm. accrued = đã cộng (kể cả HR điều chỉnh), used = đã nghỉ (trừ phần được hoàn),
     held = đang tạm giữ cho đơn chờ duyệt, available = còn dùng được = accrued - used - held.
     */
    public record LeaveBalanceResponse(int year, BigDecimal annualDays, BigDecimal accrued, BigDecimal used,
                                       BigDecimal held, BigDecimal available, List<BalanceEntryResponse> entries) {
    }

    /*
     Nghỉ đã duyệt của một người trong một ngày (cho bảng công). Hai đơn nửa ngày cùng ngày được gộp.
     paidUnits = phần công có lương của buổi nghỉ (0, 0,5 hoặc 1).
     */
    public record LeaveDay(LocalDate day, boolean morning, boolean afternoon, BigDecimal paidUnits,
                           String leaveTypeCode) {

        public boolean fullDay() {
            return morning && afternoon;
        }

        public LeavePart part() {
            return fullDay() ? LeavePart.FULL_DAY : morning ? LeavePart.MORNING : LeavePart.AFTERNOON;
        }
    }
}
