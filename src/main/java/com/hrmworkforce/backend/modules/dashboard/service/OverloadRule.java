package com.hrmworkforce.backend.modules.dashboard.service;

import com.hrmworkforce.backend.modules.project.dto.WeekLoad;

import java.util.List;

/**
 * Cảnh báo quá tải bằng luật (3.6, README module dashboard mục 3), thuần ({@code UtilizationCalculatorTest}). Một người quá tải khi:
 * <ol>
 *     <li>tổng % phân bổ một ngày làm việc vượt trần ({@code project.allocation_max_percent}), hoặc</li>
 *     <li>tải việc đang mở của một tuần lớn hơn năng lực tuần đó (cùng cách tính lưới năng lực của dự án).</li>
 * </ol>
 */
final class OverloadRule {

    private OverloadRule() {
    }

    static boolean overAllocated(UtilizationCalculator.PersonLoad load) {
        return load.firstOverDay() != null;
    }

    static List<WeekLoad> overCapacityWeeks(List<WeekLoad> weeks) {
        return weeks.stream().filter(WeekLoad::overloaded).toList();
    }

    static boolean overloaded(UtilizationCalculator.PersonLoad load, List<WeekLoad> weeks) {
        return overAllocated(load) || !overCapacityWeeks(weeks).isEmpty();
    }
}
