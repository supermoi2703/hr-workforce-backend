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
    // Ngày có đơn WFH đã duyệt và đủ lần chấm (remote-work.md mục 8). Thiếu lần chấm thì ghi như ngày thường.
    REMOTE,
    // Ngày làm việc đã qua mà không có lần chấm nào và không có đơn nghỉ (giải trình: chưa làm).
    ABSENT,
    // Ngày làm việc chưa tới (hoặc hôm nay chưa chấm).
    UPCOMING,
    HOLIDAY,
    // Ngày nghỉ hằng tuần.
    OFF,
    // Nghỉ cả ngày có đơn đã duyệt: loại có lương / không lương. Nghỉ nửa ngày thì trạng thái là của buổi còn lại.
    LEAVE_PAID,
    LEAVE_UNPAID,
    // Ngày nằm trong sự cố chấm công của văn phòng (attendance_incidents): công theo quyết định sự cố, không theo lần chấm.
    INCIDENT
}
