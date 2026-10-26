package com.hrmworkforce.backend.modules.calendar.dto;

import com.hrmworkforce.backend.modules.calendar.enums.DayType;

import java.time.LocalTime;
import java.util.Objects;

/**
 * Lịch mặc định của một văn phòng trong một ngày: loại ngày và giờ làm sáng/chiều, tính theo giờ địa phương của
 * văn phòng.
 * <p>
 * Giờ làm luôn có, kể cả ngày nghỉ (đó là giờ mặc định của văn phòng); người gọi xem {@link #dayType()} trước.
 * Giờ riêng của một nhân viên sau khi xin đổi giờ làm không nằm ở đây mà thuộc module đơn từ (cụm B).
 */
public record WorkSchedule(
        DayType dayType,
        LocalTime morningStart,
        LocalTime morningEnd,
        LocalTime afternoonStart,
        LocalTime afternoonEnd
) {

    public WorkSchedule {
        Objects.requireNonNull(dayType, "dayType");
        Objects.requireNonNull(morningStart, "morningStart");
        Objects.requireNonNull(morningEnd, "morningEnd");
        Objects.requireNonNull(afternoonStart, "afternoonStart");
        Objects.requireNonNull(afternoonEnd, "afternoonEnd");
        if (!morningStart.isBefore(morningEnd)
                || morningEnd.isAfter(afternoonStart)
                || !afternoonStart.isBefore(afternoonEnd)) {
            throw new IllegalArgumentException("Working hours must be ordered: morning start < morning end"
                    + " <= afternoon start < afternoon end");
        }
    }

    public boolean isWorkingDay() {
        return dayType == DayType.WORKING_DAY;
    }
}
