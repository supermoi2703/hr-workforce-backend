package com.hrmworkforce.backend.modules.overtime.dto;

import com.hrmworkforce.backend.modules.calendar.enums.DayType;

// Phút làm thêm đã tính xong của một người trong một tháng: thường và đêm theo ba loại ngày (cho lương).
public record OvertimeMinutes(int normal, int normalNight, int weeklyOff, int weeklyOffNight, int holiday,
                              int holidayNight) {

    public static final OvertimeMinutes ZERO = new OvertimeMinutes(0, 0, 0, 0, 0, 0);

    public OvertimeMinutes plus(DayType dayType, int day, int night) {
        return switch (dayType) {
            case WORKING_DAY -> new OvertimeMinutes(normal + day, normalNight + night, weeklyOff, weeklyOffNight,
                    holiday, holidayNight);
            case WEEKLY_OFF -> new OvertimeMinutes(normal, normalNight, weeklyOff + day, weeklyOffNight + night,
                    holiday, holidayNight);
            case HOLIDAY -> new OvertimeMinutes(normal, normalNight, weeklyOff, weeklyOffNight, holiday + day,
                    holidayNight + night);
        };
    }

    public int total() {
        return normal + normalNight + weeklyOff + weeklyOffNight + holiday + holidayNight;
    }
}
