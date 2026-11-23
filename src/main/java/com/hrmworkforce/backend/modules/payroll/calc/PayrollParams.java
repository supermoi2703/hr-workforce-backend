package com.hrmworkforce.backend.modules.payroll.calc;

import java.math.BigDecimal;
import java.util.List;

/*
 Tham số tính lương đã resolve theo ngày cuối kỳ (docs/policies/payroll-formula.md mục 4). Lưu cứng vào phiếu nên
 là record bất biến. Tỷ lệ viết dạng thập phân (0,08 = 8%).
 */
public record PayrollParams(
        BigDecimal rateSocial, BigDecimal rateHealth, BigDecimal rateUnemployment,
        BigDecimal socialHealthCap, BigDecimal unemploymentCap, BigDecimal regionMinWage,
        BigDecimal personalDeduction, BigDecimal dependentDeduction, List<Bracket> brackets,
        BigDecimal lunchExemptCap, BigDecimal hoursPerDay,
        BigDecimal otNormalRate, BigDecimal otWeeklyOffRate, BigDecimal otHolidayRate,
        BigDecimal otNightNormalRate, BigDecimal otNightWeeklyOffRate, BigDecimal otNightHolidayRate,
        BigDecimal otMonthlyHourCap, BigDecimal roundUnit) {

    // upTo = null là bậc cuối (không giới hạn trên).
    public record Bracket(BigDecimal upTo, BigDecimal rate) {
    }

    public PayrollParams {
        brackets = List.copyOf(brackets);
    }

    // Mặc định theo đặc tả: vùng I, lương cơ sở 2.530.000 (trần 20 lần), kỳ thuế 2026.
    public static PayrollParams defaults() {
        BigDecimal minWage = new BigDecimal("5310000");
        BigDecimal baseSalary = new BigDecimal("2530000");
        BigDecimal twenty = BigDecimal.valueOf(20);
        return new PayrollParams(
                new BigDecimal("0.08"), new BigDecimal("0.015"), new BigDecimal("0.01"),
                baseSalary.multiply(twenty), minWage.multiply(twenty), minWage,
                new BigDecimal("15500000"), new BigDecimal("6200000"),
                List.of(new Bracket(new BigDecimal("10000000"), new BigDecimal("0.05")),
                        new Bracket(new BigDecimal("30000000"), new BigDecimal("0.10")),
                        new Bracket(new BigDecimal("60000000"), new BigDecimal("0.20")),
                        new Bracket(new BigDecimal("100000000"), new BigDecimal("0.30")),
                        new Bracket(null, new BigDecimal("0.35"))),
                new BigDecimal("1200000"), BigDecimal.valueOf(8),
                new BigDecimal("1.5"), new BigDecimal("2"), new BigDecimal("3"),
                new BigDecimal("2"), new BigDecimal("2.7"), new BigDecimal("3.9"),
                BigDecimal.valueOf(40), BigDecimal.ONE);
    }
}
