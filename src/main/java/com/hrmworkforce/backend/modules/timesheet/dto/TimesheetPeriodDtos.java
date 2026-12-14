package com.hrmworkforce.backend.modules.timesheet.dto;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetLateChange;
import com.hrmworkforce.backend.modules.timesheet.enums.LateChangeSource;
import com.hrmworkforce.backend.modules.timesheet.enums.PeriodStatus;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/*
 DTO kỳ công và thay đổi muộn (kich-ban-chot-ky.md mục 5). month là chuỗi yyyy-MM.
 */
public final class TimesheetPeriodDtos {

    // Tối đa bao nhiêu dòng chặn trả trong lock-check / lỗi chốt (kèm total).
    public static final int MAX_BLOCKERS = 200;

    private TimesheetPeriodDtos() {
    }

    // Một dòng danh sách kỳ. lockedByName chỉ dành cho HR (danh sách kỳ yêu cầu attendance:manage).
    public record PeriodRow(String month, PeriodStatus status, LocalDate startDate, LocalDate endDate, Instant lockedAt,
                            String lockedByName, boolean canLock, long blockerCount) {
    }

    // Mọi nhân viên đều xem được: không có người chốt, không có số liệu tóm tắt.
    public record PeriodStatusResponse(String month, PeriodStatus status, Instant lockedAt) {
    }

    // reason có thể là MISSING_OUT_UNDECIDED hoặc PENDING_OVERTIME.
    public record Blocker(UUID employeeId, String employeeCode, String name, UUID officeId, LocalDate date,
                          String reason) {
    }

    public record Warnings(long pendingExplanations, long pendingLeaveRequests, long absentUnexplained,
                           long employeesWithoutRows) {
    }

    // scope: COMPANY hoặc OFFICE (HR văn phòng chỉ thấy phần của mình).
    public record LockCheckResponse(String month, PeriodStatus status, boolean canLock, String scope,
                                    List<Blocker> blockers, long blockerTotal, Warnings warnings,
                                    List<OfficeRef> unclosedOffices) {
    }

    public record OfficeRef(UUID officeId, String officeName) {
    }

    public enum OfficeStatus {
        OPEN, PARTIAL, CLOSED
    }

    public record OfficeClosingRow(UUID officeId, String officeName, OfficeStatus status, long employees,
                                   long closedEmployees, long missingOut, long pendingOvertime, long openDisputes,
                                   long notResponded, Instant closedAt, String closedByName, Instant reopenedAt,
                                   String reopenedByName, String reopenReason, boolean canClose, boolean canReopen) {
    }

    public record ReopenOfficeRequest(@NotBlank @Size(max = 1000) String reason) {
    }

    public record LockSummary(long employees, long days, long changedDays, Warnings warnings) {
    }

    public record LockResponse(String month, PeriodStatus status, Instant lockedAt, UUID lockedBy,
                               LockSummary summary, Warnings warnings, boolean alreadyLocked) {
    }

    public record LateChangeRequest(@NotNull UUID employeeId, @NotNull LocalDate date, BigDecimal proposedPaidUnits,
                                    @Size(max = 1000) String reason) {
    }

    public record LateChangeResponse(UUID id, UUID employeeId, LocalDate workDate, String month, LateChangeSource source,
                                     String refType, UUID refId, BigDecimal proposedPaidUnits, String reason,
                                     UUID createdBy, Instant createdAt, LocalDate consumedPayrollPeriod,
                                     String employeeCode, String employeeName, String officeName) {

        public static LateChangeResponse of(TimesheetLateChange c, EmployeeSummary employee, String officeName) {
            return new LateChangeResponse(c.getId(), c.getEmployeeId(), c.getWorkDate(),
                    c.getWorkDate().toString().substring(0, 7), c.getSource(), c.getRefType(), c.getRefId(),
                    c.getProposedPaidUnits(), c.getReason(), c.getCreatedBy(), c.getCreatedAt(),
                    c.getConsumedPayrollPeriod(), employee == null ? null : employee.employeeCode(),
                    employee == null ? null : employee.fullName(), officeName);
        }
    }
}
