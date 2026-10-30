package com.hrmworkforce.backend.modules.attendance.event;

import java.time.LocalDate;
import java.util.UUID;

// Phát khi ghi một lần chấm mới (không phát với lần chấm trùng). Bảng công nghe để tính lại ngày đó.
public record AttendancePunchRecordedEvent(UUID employeeId, LocalDate workDate) {
}
