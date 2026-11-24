package com.hrmworkforce.backend.modules.kpi.calc;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/*
 Tham số của KpiCalculator (khóa kpi.* và payroll.kpi_cap / payroll.kpi_min_threshold, đọc theo ngày cuối tháng qua
 KpiParamsProvider). ratingFactors[i] là hệ số của điểm PM i + 1 (năm phần tử, điểm 1..5).
 */
public record KpiParams(BigDecimal weightOnTime, BigDecimal weightAttendance, BigDecimal weightRating,
                        BigDecimal targetOnTime, BigDecimal targetAttendance, BigDecimal criterionCap,
                        BigDecimal overallCap, BigDecimal minThreshold, List<BigDecimal> ratingFactors) {

    public static final int RATING_MIN = 1;
    public static final int RATING_MAX = 5;

    public KpiParams {
        Objects.requireNonNull(weightOnTime);
        Objects.requireNonNull(weightAttendance);
        Objects.requireNonNull(weightRating);
        Objects.requireNonNull(targetOnTime);
        Objects.requireNonNull(targetAttendance);
        Objects.requireNonNull(criterionCap);
        Objects.requireNonNull(overallCap);
        Objects.requireNonNull(minThreshold);
        ratingFactors = List.copyOf(ratingFactors);
        if (ratingFactors.size() != RATING_MAX) {
            throw new IllegalArgumentException("ratingFactors must have one factor per rating 1..5");
        }
        if (targetOnTime.signum() <= 0 || targetAttendance.signum() <= 0) {
            throw new IllegalArgumentException("KPI targets must be positive");
        }
    }

    public BigDecimal factorOf(int rating) {
        if (rating < RATING_MIN || rating > RATING_MAX) {
            throw new IllegalArgumentException("Rating must be between 1 and 5");
        }
        return ratingFactors.get(rating - 1);
    }
}
