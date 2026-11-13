package com.hrmworkforce.backend.modules.project.dto;

import java.time.LocalDate;

/**
 * Năng lực và tải việc của một người trong một tuần, cho {@code CapacityService.weeklyLoad} (dashboard 3.6).
 *
 * @param weekStart       thứ Hai
 * @param capacityMinutes phút làm được (ngày làm việc trừ nghỉ đã duyệt)
 * @param loadMinutes     phút còn lại của việc đang mở có hạn trong tuần (việc quá hạn dồn vào tuần này)
 */
public record WeekLoad(LocalDate weekStart, int capacityMinutes, int loadMinutes) {

    public boolean overloaded() {
        return loadMinutes > capacityMinutes;
    }
}
