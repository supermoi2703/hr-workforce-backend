package com.hrmworkforce.backend.modules.calendar.dto;

import com.hrmworkforce.backend.modules.calendar.enums.DayType;

import java.time.Duration;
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

    // Nghỉ trưa cố định, một ngày 8 giờ làm (docs/policies/attendance.md mục 1): giờ kết thúc = giờ bắt đầu + 9 giờ.
    public static final LocalTime LUNCH_START = LocalTime.of(12, 0);
    public static final LocalTime LUNCH_END = LocalTime.of(13, 0);
    public static final Duration DAY_SPAN = Duration.ofHours(9);

    // Lịch của một ngày khi chỉ biết giờ bắt đầu (giờ văn phòng hoặc giờ nhân viên đăng ký). Bắt đầu phải trước 12:00.
    public static WorkSchedule ofStart(DayType dayType, LocalTime start) {
        return new WorkSchedule(dayType, start, LUNCH_START, LUNCH_END, start.plus(DAY_SPAN));
    }

    // Cùng loại ngày, đổi giờ bắt đầu (áp giờ riêng của nhân viên lên lịch văn phòng).
    public WorkSchedule withStart(LocalTime start) {
        return ofStart(dayType, start);
    }

    public boolean isWorkingDay() {
        return dayType == DayType.WORKING_DAY;
    }
}
