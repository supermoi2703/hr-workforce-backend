package com.hrmworkforce.backend.modules.timesheet.dto;

import java.math.BigDecimal;

/*
 Chuyên cần một người trong một tháng (TimesheetQueryService.attendanceOf), cho KPI.
  - paidUnits (W): tổng công hưởng lương đã lưu trong thời gian làm việc của tháng; ngày chờ HR quyết không cộng.
  - standardDays (N): số ngày làm việc của lịch văn phòng trong thời gian làm việc của tháng (từ ngày vào làm, tới ngày
    nghỉ việc). Không làm ngày nào trong tháng thì 0.
 */
public record MonthAttendance(BigDecimal paidUnits, int standardDays) {
}
