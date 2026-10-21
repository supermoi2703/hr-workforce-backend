package com.hrmworkforce.backend.modules.calendar.enums;

/**
 * Loại ngày theo lịch của một văn phòng. Ngày lễ trùng ngày nghỉ hằng tuần vẫn là {@link #HOLIDAY}.
 */
public enum DayType {

    /** Ngày làm việc bình thường. */
    WORKING_DAY,

    /** Ngày nghỉ hằng tuần của văn phòng (ví dụ thứ Bảy, Chủ nhật). */
    WEEKLY_OFF,

    /** Ngày lễ của văn phòng. */
    HOLIDAY
}
