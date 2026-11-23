package com.hrmworkforce.backend.modules.payroll.calc;

import com.hrmworkforce.backend.modules.payroll.calc.PayrollInput.Segment;
import com.hrmworkforce.backend.modules.payroll.calc.PayrollParams.Bracket;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/*
 Kỳ vọng rút từ docs/policies/payroll-formula.md (mục 7: ca tính tay, ví dụ KPI) và
 research_notes/dac-ta-luong-v1.md (PR-03, PR-08, PR-11). Tháng 10/2026, vùng I, N = 22.
 */
class PayrollCalculatorTest {

    private static final PayrollParams P = PayrollParams.defaults();
    private static final YearMonth OCT = YearMonth.of(2026, 10);

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    private static Segment seg(String base, String lunch, String other, String days) {
        return new Segment(d(base), d(lunch), d(other), d(days));
    }

    // Đầu vào một đoạn lương; lương đóng BH = lương cơ bản, N = 22.
    private static PayrollInput one(String base, String lunch, String other, String days, int deps) {
        return in(List.of(seg(base, lunch, other, days)), base, deps, null, "0", "0", "0", "0", "0", "0", false);
    }

    private static PayrollInput in(List<Segment> segs, String si, int deps, String kpi, String perf, String otN,
                                   String otW, String otH, String bonus, String adjust, boolean exempt) {
        return new PayrollInput(OCT, d("22"), segs, d(si), deps, kpi == null ? null : d(kpi), d(perf), d(otN),
                d(otW), d(otH), null, null, null, d(bonus), d(adjust), exempt);
    }

    // Tham số không BH, không giảm trừ: thu nhập tính thuế = Gross, để thử riêng biểu thuế.
    private static PayrollParams taxOnly() {
        BigDecimal z = BigDecimal.ZERO;
        return new PayrollParams(z, z, z, P.socialHealthCap(), P.unemploymentCap(), z, z, z, P.brackets(),
                P.lunchExemptCap(), P.hoursPerDay(), P.otNormalRate(), P.otWeeklyOffRate(), P.otHolidayRate(),
                P.otNightNormalRate(), P.otNightWeeklyOffRate(), P.otNightHolidayRate(), P.otMonthlyHourCap(), P.roundUnit());
    }

    private static PayrollResult taxOf(String gross) {
        return PayrollCalculator.calculate(one(gross, "0", "0", "22", 0), taxOnly());
    }

    @Test
    void case1_fullMonth() {
        PayrollResult r = PayrollCalculator.calculate(one("20000000", "1000000", "0", "22", 0), P);
        assertThat(r.gross()).isEqualByComparingTo("21000000");
        assertThat(r.insurance()).isEqualByComparingTo("2100000");
        assertThat(r.taxableIncome()).isEqualByComparingTo("20000000");
        assertThat(r.taxBase()).isEqualByComparingTo("2400000");
        assertThat(r.pit()).isEqualByComparingTo("120000");
        assertThat(r.net()).isEqualByComparingTo("18780000");
        assertThat(r.warnings()).isEmpty();
    }

    @Test
    void case1b_withAdjust() {
        PayrollInput i = in(List.of(seg("20000000", "1000000", "0", "22")), "20000000", 0, null, "0", "0", "0", "0",
                "0", "952381", false);
        PayrollResult r = PayrollCalculator.calculate(i, P);
        assertThat(r.taxableIncome()).isEqualByComparingTo("20952381");
        assertThat(r.taxBase()).isEqualByComparingTo("3352381");
        assertThat(r.pit()).isEqualByComparingTo("167619");
        assertThat(r.net()).isEqualByComparingTo("19684762");
    }

    @Test
    void case2_unpaidLeaveAndLate() {
        PayrollResult r = PayrollCalculator.calculate(one("15000000", "1200000", "800000", "20.8", 0), P);
        assertThat(r.line("BASIC").amount()).isEqualByComparingTo("14181818");
        assertThat(r.line("ALLOWANCE_LUNCH").amount()).isEqualByComparingTo("1134545");
        assertThat(r.line("ALLOWANCE_OTHER").amount()).isEqualByComparingTo("756364");
        assertThat(r.gross()).isEqualByComparingTo("16072727");
        assertThat(r.insurance()).isEqualByComparingTo("1575000");
        assertThat(r.taxableIncome()).isEqualByComparingTo("14938182");
        assertThat(r.taxBase()).isEqualByComparingTo("0");
        assertThat(r.pit()).isEqualByComparingTo("0");
        assertThat(r.net()).isEqualByComparingTo("14497727");
    }

    @Test
    void case3_overtimeTwoDependents() {
        PayrollInput i = in(List.of(seg("40000000", "1200000", "0", "22")), "40000000", 2, null, "0", "10", "8", "0",
                "0", "0", false);
        PayrollResult r = PayrollCalculator.calculate(i, P);
        assertThat(r.line("OT_NORMAL").amount()).isEqualByComparingTo("3409091");
        assertThat(r.line("OT_WEEKLY_OFF").amount()).isEqualByComparingTo("3636364");
        assertThat(r.gross()).isEqualByComparingTo("48245455");
        assertThat(r.insurance()).isEqualByComparingTo("4200000");
        assertThat(r.taxableIncome()).isEqualByComparingTo("44090909");
        assertThat(r.taxBase()).isEqualByComparingTo("11990909");
        assertThat(r.pit()).isEqualByComparingTo("699091");
        assertThat(r.net()).isEqualByComparingTo("43346364");
        assertThat(r.warnings()).isEmpty();
    }

    @Test
    void kpiExample_grossToNet() {
        PayrollInput i = in(List.of(seg("16000000", "1000000", "0", "22")), "16000000", 0, "0.9", "4000000", "0",
                "0", "0", "500000", "0", false);
        PayrollResult r = PayrollCalculator.calculate(i, P);
        assertThat(r.line("PERFORMANCE").amount()).isEqualByComparingTo("3600000");
        assertThat(r.blockA()).isEqualByComparingTo("20600000");
        assertThat(r.blockB()).isEqualByComparingTo("500000");
        assertThat(r.gross()).isEqualByComparingTo("21100000");
        assertThat(r.insurance()).isEqualByComparingTo("1680000");
        assertThat(r.taxableIncome()).isEqualByComparingTo("20100000");
        assertThat(r.taxBase()).isEqualByComparingTo("2920000");
        assertThat(r.pit()).isEqualByComparingTo("146000");
        assertThat(r.net()).isEqualByComparingTo("19274000");
    }

    @Test
    void kpiDoesNotChangeInsurance() {
        PayrollInput low = in(List.of(seg("16000000", "0", "0", "22")), "16000000", 0, "0.5", "4000000", "0", "0",
                "0", "0", "0", false);
        PayrollInput high = in(List.of(seg("16000000", "0", "0", "22")), "16000000", 0, "1.5", "4000000", "0", "0",
                "0", "0", "0", false);
        assertThat(PayrollCalculator.calculate(low, P).insurance())
                .isEqualByComparingTo(PayrollCalculator.calculate(high, P).insurance());
    }

    @Test
    void missingKpiFactor_warnsAndPerformanceIsZero() {
        PayrollInput i = in(List.of(seg("16000000", "0", "0", "22")), "16000000", 0, null, "4000000", "0", "0", "0",
                "0", "0", false);
        PayrollResult r = PayrollCalculator.calculate(i, P);
        assertThat(r.line("PERFORMANCE").amount()).isEqualByComparingTo("0");
        assertThat(r.gross()).isEqualByComparingTo("16000000");
        assertThat(r.warnings()).anyMatch(w -> w.code().equals("KPI_MISSING") && w.params() == null);
    }

    @Test
    void insuranceSalary60Million_cappedSocialHealthButNotUnemployment() {
        PayrollResult r = PayrollCalculator.calculate(one("60000000", "0", "0", "22", 0), P);
        assertThat(r.insurance()).isEqualByComparingTo("5407000");
    }

    @Test
    void insuranceSalaryBelowRegionMin_raisedToFloor() {
        // sàn 5.310.000: 8% = 424.800, 1,5% = 79.650, 1% = 53.100.
        PayrollInput i = in(List.of(seg("5000000", "0", "0", "22")), "5000000", 0, null, "0", "0", "0", "0", "0",
                "0", false);
        assertThat(PayrollCalculator.calculate(i, P).insurance()).isEqualByComparingTo("557550");
    }

    @Test
    void taxBase4076000_pit203800() {
        PayrollResult r = taxOf("4076000");
        assertThat(r.taxBase()).isEqualByComparingTo("4076000");
        assertThat(r.pit()).isEqualByComparingTo("203800");
    }

    @Test
    void bracketBoundaries() {
        assertThat(taxOf("10000000").pit()).isEqualByComparingTo("500000");
        assertThat(taxOf("10000001").pit()).isEqualByComparingTo("500000"); // 0,1 đồng bậc 10% làm tròn về 0
        assertThat(taxOf("30000000").pit()).isEqualByComparingTo("2500000");
        assertThat(taxOf("60000000").pit()).isEqualByComparingTo("8500000");
        assertThat(taxOf("100000000").pit()).isEqualByComparingTo("20500000");
        assertThat(taxOf("101000000").pit()).isEqualByComparingTo("20850000");
    }

    @Test
    void multipleSalarySegments() {
        PayrollInput i = in(List.of(seg("20000000", "0", "0", "11"), seg("24000000", "0", "0", "11")), "24000000",
                0, null, "0", "0", "0", "0", "0", "0", false);
        PayrollResult r = PayrollCalculator.calculate(i, P);
        assertThat(r.line("BASIC").amount()).isEqualByComparingTo("22000000");
        assertThat(r.warnings()).isEmpty();
    }

    @Test
    void exemptSubject_noInsuranceNoTax() {
        PayrollInput i = in(List.of(seg("10000000", "1000000", "0", "22")), "10000000", 0, null, "0", "0", "0", "0",
                "0", "0", true);
        PayrollResult r = PayrollCalculator.calculate(i, P);
        assertThat(r.insurance()).isEqualByComparingTo("0");
        assertThat(r.pit()).isEqualByComparingTo("0");
        assertThat(r.net()).isEqualByComparingTo("11000000");
        assertThat(r.net()).isEqualByComparingTo(r.gross());
        assertThat(r.line("EXEMPT_NOTE").explanation()).contains("tự khai");
    }

    @Test
    void paidDaysAboveStandard_warns() {
        PayrollResult r = PayrollCalculator.calculate(one("20000000", "0", "0", "23", 0), P);
        assertThat(r.warnings()).anyMatch(w -> w.code().equals("W_GT_N")
                && new BigDecimal(w.params().get("w").toString()).compareTo(new BigDecimal("23")) == 0
                && new BigDecimal(w.params().get("n").toString()).compareTo(new BigDecimal("22")) == 0);
        assertThat(r.line("BASIC").amount()).isEqualByComparingTo("20000000");
    }

    @Test
    void overtimeOver40Hours_warnsButPaysAll() {
        PayrollInput i = in(List.of(seg("22000000", "0", "0", "22")), "22000000", 0, null, "0", "41", "0", "0", "0",
                "0", false);
        PayrollResult r = PayrollCalculator.calculate(i, P);
        // đơn giá giờ = 22.000.000 / 176 = 125.000; 41 x 125.000 x 1,5 = 7.687.500
        assertThat(r.line("OT_NORMAL").amount()).isEqualByComparingTo("7687500");
        assertThat(r.warnings()).anyMatch(w -> w.code().equals("OT_MONTH_CAP")
                && new BigDecimal(w.params().get("hours").toString()).compareTo(new BigDecimal("41")) == 0
                && new BigDecimal(w.params().get("cap").toString()).compareTo(new BigDecimal("40")) == 0);
    }

    // OT đêm (ot-kpi.md mục 1.4): dòng riêng theo loại ngày, hệ số 200% / 270% / 390%; phần trên giờ thường miễn thuế.
    @Test
    void nightOvertime_ownLinesAndTaxExemptPremium() {
        PayrollInput i = new PayrollInput(OCT, d("22"), List.of(seg("22000000", "0", "0", "22")), d("22000000"), 0,
                null, d("0"), d("0"), d("0"), d("0"), d("2"), d("3.5"), d("1"), d("0"), d("0"), false);
        PayrollResult r = PayrollCalculator.calculate(i, P);
        // đơn giá giờ 125.000: 2 x 125.000 x 2 = 500.000; 3,5 x 125.000 x 2,7 = 1.181.250; 1 x 125.000 x 3,9 = 487.500
        assertThat(r.line("OT_NIGHT_NORMAL").amount()).isEqualByComparingTo("500000");
        assertThat(r.line("OT_NIGHT_WEEKLY_OFF").amount()).isEqualByComparingTo("1181250");
        assertThat(r.line("OT_NIGHT_HOLIDAY").amount()).isEqualByComparingTo("487500");
        assertThat(r.blockB()).isEqualByComparingTo("2168750");
        assertThat(r.gross()).isEqualByComparingTo("24168750");
        // chịu thuế = Gross - phần trả hơn giờ thường (250.000 + 743.750 + 362.500)
        assertThat(r.taxableIncome()).isEqualByComparingTo("22812500");
        assertThat(r.warnings()).noneMatch(w -> w.code().equals("OT_MONTH_CAP"));
    }

    @Test
    void monthCapCountsDayAndNightHoursTogether() {
        PayrollInput i = new PayrollInput(OCT, d("22"), List.of(seg("22000000", "0", "0", "22")), d("22000000"), 0,
                null, d("0"), d("30"), d("0"), d("0"), d("12"), d("0"), d("0"), d("0"), d("0"), false);
        PayrollResult r = PayrollCalculator.calculate(i, P);
        assertThat(r.warnings()).anyMatch(w -> w.code().equals("OT_MONTH_CAP")
                && new BigDecimal(w.params().get("hours").toString()).compareTo(new BigDecimal("42")) == 0);
    }

    @Test
    void negativeNet_warns() {
        PayrollInput i = in(List.of(seg("10000000", "0", "0", "22")), "10000000", 0, null, "0", "0", "0", "0", "0",
                "-30000000", false);
        PayrollResult r = PayrollCalculator.calculate(i, P);
        assertThat(r.net().signum()).isNegative();
        assertThat(r.warnings()).anyMatch(w -> w.code().equals("NET_NEGATIVE"));
    }

    @Test
    void netBelowRegionMinimum_warns() {
        PayrollResult r = PayrollCalculator.calculate(one("5000000", "0", "0", "22", 0), P);
        assertThat(r.net()).isEqualByComparingTo("4442450");
        assertThat(r.warnings()).anyMatch(w -> w.code().equals("NET_BELOW_MIN_WAGE"));
    }

    @Test
    void zeroPaidDays_noPayButInsuranceStillCharged() {
        PayrollResult r = PayrollCalculator.calculate(one("20000000", "1000000", "500000", "0", 0), P);
        assertThat(r.gross()).isEqualByComparingTo("0");
        assertThat(r.line("BASIC").amount()).isEqualByComparingTo("0");
        assertThat(r.insurance()).isEqualByComparingTo("2100000");
        assertThat(r.pit()).isEqualByComparingTo("0");
        assertThat(r.net()).isEqualByComparingTo("-2100000");
    }

    @Test
    void defaultsMatchSpec() {
        assertThat(P.regionMinWage()).isEqualByComparingTo("5310000");
        assertThat(P.socialHealthCap()).isEqualByComparingTo("50600000");
        assertThat(P.unemploymentCap()).isEqualByComparingTo("106200000");
        assertThat(P.brackets()).extracting(Bracket::rate).extracting(BigDecimal::doubleValue)
                .containsExactly(0.05, 0.10, 0.20, 0.30, 0.35);
    }
}
