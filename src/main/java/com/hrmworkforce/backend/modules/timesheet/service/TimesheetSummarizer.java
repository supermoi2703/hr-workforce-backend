package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.TimesheetDayResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.TimesheetSummary;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;

import java.math.BigDecimal;
import java.util.List;

/*
 Tổng hợp các ngày công thành số liệu cuối bảng. Lớp tĩnh, không phụ thuộc bean nào, để TimesheetService và
 TimesheetQueryService dùng chung.
 */
public final class TimesheetSummarizer {

    private static final BigDecimal HALF = new BigDecimal("0.5");

    private TimesheetSummarizer() {
    }

    public static TimesheetSummary summarize(List<TimesheetDayResponse> days) {
        BigDecimal paid = BigDecimal.ZERO;
        BigDecimal leaveDays = BigDecimal.ZERO;
        BigDecimal remoteDays = BigDecimal.ZERO;
        int lateCount = 0, lateMinutes = 0, earlyCount = 0, earlyMinutes = 0, absent = 0, missingOut = 0, outside = 0;
        for (TimesheetDayResponse d : days) {
            // paidUnits null = ngày chờ HR quyết, chưa có công nên không cộng (Q3).
            if (d.paidUnits() != null) {
                paid = paid.add(d.paidUnits());
            }
            if (d.leavePart() != null) {
                leaveDays = leaveDays.add(d.leavePart() == LeavePart.FULL_DAY ? BigDecimal.ONE : HALF);
            }
            if (d.lateMinutes() > 0) {
                lateCount++;
                lateMinutes += d.lateMinutes();
            }
            if (d.earlyMinutes() > 0) {
                earlyCount++;
                earlyMinutes += d.earlyMinutes();
            }
            if (d.status() == TimesheetStatus.ABSENT) {
                absent++;
            }
            // Chỉ đếm ngày còn chờ quyết: MISSING_OUT đã có quyết định HR (công khác null) không còn là thiếu giờ ra (TQ-35).
            if (d.status() == TimesheetStatus.MISSING_OUT && d.paidUnits() == null) {
                missingOut++;
            }
            if (d.status() == TimesheetStatus.REMOTE) {
                remoteDays = remoteDays.add(d.remotePart() == LeavePart.FULL_DAY ? BigDecimal.ONE : HALF);
            }
            if (d.outsideOffice()) {
                outside++;
            }
        }
        return new TimesheetSummary(paid, lateCount, lateMinutes, earlyCount, earlyMinutes, absent, missingOut,
                leaveDays, remoteDays, outside);
    }
}
