package com.hrmworkforce.backend.modules.leave.enums;

// Nghỉ cả ngày hoặc một buổi. Buổi sáng: giờ bắt đầu → 12:00; buổi chiều: 13:00 → giờ kết thúc.
public enum LeavePart {
    FULL_DAY,
    MORNING,
    AFTERNOON;

    public boolean coversMorning() {
        return this != AFTERNOON;
    }

    public boolean coversAfternoon() {
        return this != MORNING;
    }

    public boolean overlaps(LeavePart other) {
        return (coversMorning() && other.coversMorning()) || (coversAfternoon() && other.coversAfternoon());
    }
}
