package com.hrmworkforce.backend.modules.timesheet.enums;

// Giờ làm của một ngày lấy từ đâu.
public enum ScheduleSource {
    // Giờ mặc định của văn phòng (tham số calendar.work_start).
    OFFICE,
    // Giờ nhân viên đã đăng ký và được duyệt.
    PERSONAL
}
