package com.hrmworkforce.backend.modules.timesheet.dto;

import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetDay;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.TimesheetDayResponse;
import com.hrmworkforce.backend.modules.timesheet.enums.PaidUnitsSource;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

/*
 Một dòng bảng công đã lưu, trả cho module khác qua TimesheetQueryService (không trả entity).
 paidUnits null khi ngày MISSING_OUT còn chờ HR quyết công.
 leavePart / leaveTypeCode / remotePart null nếu ngày đó không có đơn; outsideOffice: có chấm cá nhân mà không có WFH.
 */
public record TimesheetDayView(LocalDate workDate, DayType dayType, TimesheetStatus status, LocalTime scheduledStart,
                               LocalTime scheduledEnd, Instant firstIn, Instant lastOut, int lateMinutes,
                               int earlyMinutes, int workedMinutes, BigDecimal paidUnits, LeavePart leavePart,
                               String leaveTypeCode, LeavePart remotePart, boolean outsideOffice,
                               UUID currentAdjustmentId, PaidUnitsSource source, boolean needsReview) {

    public TimesheetDayView(LocalDate workDate, DayType dayType, TimesheetStatus status, LocalTime scheduledStart,
                            LocalTime scheduledEnd, Instant firstIn, Instant lastOut, int lateMinutes,
                            int earlyMinutes, int workedMinutes, BigDecimal paidUnits, LeavePart leavePart,
                            String leaveTypeCode, LeavePart remotePart, boolean outsideOffice) {
        this(workDate, dayType, status, scheduledStart, scheduledEnd, firstIn, lastOut, lateMinutes, earlyMinutes,
                workedMinutes, paidUnits, leavePart, leaveTypeCode, remotePart, outsideOffice, null,
                PaidUnitsSource.SCAN, false);
    }

    public static TimesheetDayView of(TimesheetDay d) {
        return new TimesheetDayView(d.getWorkDate(), d.getDayType(), d.getStatus(), d.getScheduledStart(),
                d.getScheduledEnd(), d.getFirstIn(), d.getLastOut(), d.getLateMinutes(), d.getEarlyMinutes(),
                d.getWorkedMinutes(), d.getPaidUnits(), d.getLeavePart(), d.getLeaveTypeCode(), d.getRemotePart(),
                d.isOutsideOffice(), d.getCurrentAdjustmentId(), PaidUnitsSource.valueOf(d.getPaidUnitsSource()),
                d.isNeedsReview());
    }

    public static TimesheetDayView of(TimesheetDayResponse d) {
        return new TimesheetDayView(d.workDate(), d.dayType(), d.status(), d.scheduledStart(), d.scheduledEnd(),
                d.firstIn(), d.lastOut(), d.lateMinutes(), d.earlyMinutes(), d.workedMinutes(), d.paidUnits(),
                d.leavePart(), d.leaveTypeCode(), d.remotePart(), d.outsideOffice(), d.currentAdjustmentId(),
                d.source(), d.needsReview());
    }
}
