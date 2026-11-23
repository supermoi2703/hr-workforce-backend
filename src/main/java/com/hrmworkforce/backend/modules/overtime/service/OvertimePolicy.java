package com.hrmworkforce.backend.modules.overtime.service;

import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;

/*
 Đọc tham số làm thêm giờ theo ngày làm thêm (toàn công ty). Ngưỡng nằm ở policy, không viết số cứng trong code.
 Trần tháng / năm và giờ chuẩn mỗi ngày dùng chung khóa payroll.*.
 */
@Component
@RequiredArgsConstructor
public class OvertimePolicy {

    static final String CLAIM_WINDOW = "overtime.claim_window_working_days";
    static final String DAILY_RATIO = "overtime.max_daily_ratio_working_day";
    static final String DAILY_TOTAL_HOURS = "overtime.max_daily_total_hours";
    static final String ENFORCE_CAPS = "overtime.enforce_caps";
    static final String ROUNDING = "overtime.rounding_minutes";
    static final String LATEST_END = "overtime.latest_end_next_day";
    static final String PUNCH_GRACE = "overtime.punch_grace_minutes";
    static final String NIGHT_START = "overtime.night_start";
    static final String NIGHT_END = "overtime.night_end";
    static final String HOURS_PER_DAY = "payroll.hours_per_day";
    static final String MONTH_CAP = "payroll.ot_monthly_hour_cap";
    static final String YEAR_CAP = "payroll.ot_yearly_hour_cap";

    private final PolicySettings settings;

    public record Values(int claimWindowWorkingDays, BigDecimal dailyRatio, int dailyTotalHours, boolean enforceCaps,
                         int roundingMinutes, LocalTime latestEndNextDay, int punchGraceMinutes, LocalTime nightStart,
                         LocalTime nightEnd, BigDecimal hoursPerDay, BigDecimal monthCapHours,
                         BigDecimal yearCapHours) {

        // Trần phút của một ngày làm việc: tỷ lệ x giờ chuẩn.
        public int workingDayCapMinutes() {
            return dailyRatio.multiply(hoursPerDay).multiply(BigDecimal.valueOf(60)).intValue();
        }

        public int offDayCapMinutes() {
            return dailyTotalHours * 60;
        }

        public int monthCapMinutes() {
            return monthCapHours.multiply(BigDecimal.valueOf(60)).intValue();
        }

        public int yearCapMinutes() {
            return yearCapHours.multiply(BigDecimal.valueOf(60)).intValue();
        }
    }

    public Values on(LocalDate day) {
        return new Values(settings.getInt(CLAIM_WINDOW, null, day), settings.getDecimal(DAILY_RATIO, null, day),
                settings.getInt(DAILY_TOTAL_HOURS, null, day), settings.getBoolean(ENFORCE_CAPS, null, day),
                settings.getInt(ROUNDING, null, day), settings.getTime(LATEST_END, null, day),
                settings.getInt(PUNCH_GRACE, null, day), settings.getTime(NIGHT_START, null, day),
                settings.getTime(NIGHT_END, null, day), settings.getDecimal(HOURS_PER_DAY, null, day),
                settings.getDecimal(MONTH_CAP, null, day), settings.getDecimal(YEAR_CAP, null, day));
    }

    // Độ trễ cho lần chấm sau giờ kết thúc (dùng khi gán ngày cho lần chấm, đọc theo hôm nay).
    public int punchGraceMinutes(LocalDate day) {
        return settings.getInt(PUNCH_GRACE, null, day);
    }
}
