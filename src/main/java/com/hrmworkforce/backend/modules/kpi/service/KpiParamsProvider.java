package com.hrmworkforce.backend.modules.kpi.service;

import com.hrmworkforce.backend.modules.kpi.calc.KpiParams;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/*
 Dựng KpiParams từ PolicySettings theo NGÀY CUỐI THÁNG (đổi tham số giữa chừng thì tháng cũ vẫn tính ra số cũ).
 Mức đạt (kpi.target_*) được ghi đè theo văn phòng nên đọc theo văn phòng của từng người; khóa khác là toàn công ty.
 Trần chung và ngưỡng dưới dùng lại khóa của lương (ot-kpi.md mục 2.3). Thiếu khóa thì IllegalStateException.
 */
@Service
@RequiredArgsConstructor
public class KpiParamsProvider {

    public static final String WEIGHT_ON_TIME = "kpi.weight_on_time";
    public static final String WEIGHT_ATTENDANCE = "kpi.weight_attendance";
    public static final String WEIGHT_RATING = "kpi.weight_rating";
    public static final String TARGET_ON_TIME = "kpi.target_on_time";
    public static final String TARGET_ATTENDANCE = "kpi.target_attendance";
    public static final String CRITERION_CAP = "kpi.criterion_cap";
    public static final String RATING_FACTOR_PREFIX = "kpi.rating_factor_";
    public static final String LOCK_DAY = "kpi.lock_day_of_next_month";
    public static final String OVERALL_CAP = "payroll.kpi_cap";
    public static final String MIN_THRESHOLD = "payroll.kpi_min_threshold";

    private final PolicySettings policySettings;

    // officeId null = toàn công ty.
    public KpiParams resolve(YearMonth month, UUID officeId) {
        LocalDate date = month.atEndOfMonth();
        List<BigDecimal> factors = new ArrayList<>();
        for (int rating = KpiParams.RATING_MIN; rating <= KpiParams.RATING_MAX; rating++) {
            factors.add(decimal(RATING_FACTOR_PREFIX + rating, null, date));
        }
        return new KpiParams(decimal(WEIGHT_ON_TIME, null, date), decimal(WEIGHT_ATTENDANCE, null, date),
                decimal(WEIGHT_RATING, null, date), decimal(TARGET_ON_TIME, officeId, date),
                decimal(TARGET_ATTENDANCE, officeId, date), decimal(CRITERION_CAP, null, date),
                decimal(OVERALL_CAP, null, date), decimal(MIN_THRESHOLD, null, date), factors);
    }

    // Hạn khóa KPI của tháng: ngày kpi.lock_day_of_next_month của tháng sau.
    public LocalDate lockDeadline(YearMonth month) {
        return month.plusMonths(1).atDay(policySettings.getInt(LOCK_DAY, null, month.atEndOfMonth()));
    }

    private BigDecimal decimal(String key, UUID officeId, LocalDate date) {
        return policySettings.getDecimal(key, officeId, date);
    }
}
