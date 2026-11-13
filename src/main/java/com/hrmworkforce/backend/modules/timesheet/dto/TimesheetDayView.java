package com.hrmworkforce.backend.modules.timesheet.dto;

import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetDay;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/*
 Một dòng bảng công đã lưu, trả cho module khác qua TimesheetQueryService (không trả entity).
 paidUnits là giá trị đang lưu: ngày chờ HR quyết (MISSING_OUT) hiện lưu 0, đặc tả v2 muốn null (chưa có).
 leavePart / leaveTypeCode / remotePart null nếu ngày đó không có đơn; outsideOffice: có chấm cá nhân mà không có WFH.
 */
public record TimesheetDayView(LocalDate workDate, DayType dayType, TimesheetStatus status, LocalTime scheduledStart,
                               LocalTime scheduledEnd, Instant firstIn, Instant lastOut, int lateMinutes,
                               int earlyMinutes, int workedMinutes, BigDecimal paidUnits, LeavePart leavePart,
                               String leaveTypeCode, LeavePart remotePart, boolean outsideOffice) {

    public static TimesheetDayView of(TimesheetDay d) {
        return new TimesheetDayView(d.getWorkDate(), d.getDayType(), d.getStatus(), d.getScheduledStart(),
                d.getScheduledEnd(), d.getFirstIn(), d.getLastOut(), d.getLateMinutes(), d.getEarlyMinutes(),
                d.getWorkedMinutes(), d.getPaidUnits(), d.getLeavePart(), d.getLeaveTypeCode(), d.getRemotePart(),
                d.isOutsideOffice());
    }
}
