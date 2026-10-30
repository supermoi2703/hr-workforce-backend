package com.hrmworkforce.backend.modules.timesheet.enums;

// Kết quả công của một ngày (luật: docs/policies/attendance.md mục 4, 5).
public enum TimesheetStatus {
    // Đủ giờ: vào trước hoặc đúng giờ bắt đầu, ra sau hoặc đúng giờ kết thúc.
    WORK,
    LATE,
    EARLY,
    LATE_EARLY,
    // Ngày đã qua mà chỉ có một lần chấm: thiếu giờ ra, cần giải trình.
    MISSING_OUT,
    // Hôm nay, mới có lần chấm vào.
    IN_PROGRESS,
    // Ngày làm việc đã qua mà không có lần chấm nào (chưa có đơn nghỉ / giải trình: việc 2.5).
    ABSENT,
    // Ngày làm việc chưa tới (hoặc hôm nay chưa chấm).
    UPCOMING,
    HOLIDAY,
    // Ngày nghỉ hằng tuần.
    OFF
}
