package com.hrmworkforce.backend.modules.timesheet.dto;

import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.timesheet.entity.EmployeeWorkSchedule;
import com.hrmworkforce.backend.modules.timesheet.entity.ShiftChangeRequest;
import com.hrmworkforce.backend.modules.timesheet.enums.PaidUnitsSource;
import com.hrmworkforce.backend.modules.timesheet.enums.ScheduleSource;
import com.hrmworkforce.backend.modules.timesheet.enums.ShiftChangeStatus;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

public final class TimesheetDtos {

    private TimesheetDtos() {
    }

    public record EmployeeRef(UUID id, String employeeCode, String fullName) {

        public static EmployeeRef of(EmployeeSummary employee) {
            return new EmployeeRef(employee.id(), employee.employeeCode(), employee.fullName());
        }
    }

    /*
     Một ngày trên bảng công. Ngày tương lai cũng trả (giờ làm áp dụng) để vẽ lịch, nhưng không lưu.
     scheduledStart / scheduledEnd: khung phải có mặt; nghỉ nửa ngày thì là buổi còn lại.
     leavePart / leaveTypeCode: đơn nghỉ đã duyệt của ngày (null nếu không có).
     remotePart: buổi WFH đã duyệt của ngày (null nếu không có), kể cả khi chưa đủ lần chấm và ngày tương lai.
     outsideOffice: có chấm cá nhân mà không có đơn WFH đã duyệt, HR cần rà soát.
     */
    public record TimesheetDayResponse(LocalDate workDate, DayType dayType, TimesheetStatus status,
                                       ScheduleSource scheduleSource, LocalTime scheduledStart, LocalTime scheduledEnd,
                                       Instant firstIn, Instant lastOut, int lateMinutes, int earlyMinutes,
                                       int workedMinutes, BigDecimal paidUnits, LeavePart leavePart,
                                       String leaveTypeCode, LeavePart remotePart, boolean outsideOffice,
                                       UUID currentAdjustmentId, PaidUnitsSource source, boolean needsReview) {
        public TimesheetDayResponse(LocalDate workDate, DayType dayType, TimesheetStatus status,
                                    ScheduleSource scheduleSource, LocalTime scheduledStart, LocalTime scheduledEnd,
                                    Instant firstIn, Instant lastOut, int lateMinutes, int earlyMinutes,
                                    int workedMinutes, BigDecimal paidUnits, LeavePart leavePart,
                                    String leaveTypeCode, LeavePart remotePart, boolean outsideOffice) {
            this(workDate, dayType, status, scheduleSource, scheduledStart, scheduledEnd, firstIn, lastOut,
                    lateMinutes, earlyMinutes, workedMinutes, paidUnits, leavePart, leaveTypeCode, remotePart,
                    outsideOffice, null, PaidUnitsSource.SCAN, false);
        }
    }

    /*
     Tổng cuối bảng công. leaveDays: số ngày nghỉ có đơn (nửa ngày = 0,5), có hay không lương.
     remoteDays: số ngày WFH đủ lần chấm (nửa ngày = 0,5). outsideOfficeCount: số ngày có cờ chấm ngoài văn phòng.
     */
    public record TimesheetSummary(BigDecimal paidUnits, int lateCount, int lateMinutes, int earlyCount,
                                   int earlyMinutes, int absentCount, int missingOutCount, BigDecimal leaveDays,
                                   BigDecimal remoteDays, int outsideOfficeCount) {
    }

    public record EmployeeTimesheet(EmployeeRef employee, List<TimesheetDayResponse> days, TimesheetSummary summary) {
    }

    // startTime null = quay về giờ của văn phòng.
    public record ShiftChangeCreateRequest(LocalTime startTime, @Size(max = 500) String reason) {
    }

    public record ShiftChangeResponse(UUID id, LocalTime startTime, LocalTime endTime, String reason,
                                      ShiftChangeStatus status, LocalDate effectiveFrom, Instant createdAt,
                                      Instant decidedAt) {

        public static ShiftChangeResponse of(ShiftChangeRequest request) {
            LocalTime end = request.getStartTime() == null ? null
                    : request.getStartTime().plus(WorkSchedule.DAY_SPAN);
            return new ShiftChangeResponse(request.getId(), request.getStartTime(), end, request.getReason(),
                    request.getStatus(), request.getEffectiveFrom(), request.getCreatedAt(), request.getDecidedAt());
        }
    }

    public record PersonalScheduleResponse(LocalTime startTime, LocalTime endTime, LocalDate effectiveFrom,
                                           LocalDate effectiveTo) {

        public static PersonalScheduleResponse of(EmployeeWorkSchedule row) {
            return new PersonalScheduleResponse(row.getStartTime(),
                    row.getStartTime().plus(WorkSchedule.DAY_SPAN),
                    row.getEffectiveFrom(), row.getEffectiveTo());
        }
    }

    // Giờ làm của tôi: hôm nay theo giờ nào, giờ riêng sắp áp dụng, đơn đang chờ, lịch sử.
    public record MyWorkScheduleResponse(LocalDate today, ScheduleSource source, LocalTime startTime,
                                         LocalTime endTime, LocalTime lunchStart, LocalTime lunchEnd,
                                         PersonalScheduleResponse upcoming, ShiftChangeResponse pendingRequest,
                                         List<PersonalScheduleResponse> history,
                                         List<LocalTime> allowedStartTimes) {
    }
}
