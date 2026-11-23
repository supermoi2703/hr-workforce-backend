package com.hrmworkforce.backend.modules.overtime.event;

import com.hrmworkforce.backend.modules.overtime.enums.OvertimeStatus;

import java.time.LocalDate;
import java.util.UUID;

/*
 Một phiếu đổi trạng thái hoặc đổi giờ trả. Bảng công nghe sau commit để tính lại ngày đó và ghi cờ thay đổi muộn
 khi tháng đã khóa (TimesheetOvertimeListener).
 */
public record OvertimeChangedEvent(UUID overtimeId, UUID employeeId, LocalDate workDate, OvertimeStatus status) {
}
