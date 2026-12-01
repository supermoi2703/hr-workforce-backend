package com.hrmworkforce.backend.modules.calendar.enums;

// Ngày đặc biệt HR nhập tay theo thông báo của Nhà nước.
public enum SpecialDayKind {
    // Ngày lễ, ngày nghỉ bù: không làm, vẫn hưởng lương.
    HOLIDAY,
    // Ngày làm bù (vd thứ Bảy đi làm thay cho ngày nghỉ bù).
    WORKDAY,
    // Sự kiện chỉ để xem (vd khám sức khỏe buổi sáng): không đổi loại ngày, không ảnh hưởng công / lương.
    EVENT
}
