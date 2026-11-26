package com.hrmworkforce.backend.modules.payroll.calc;

import com.hrmworkforce.backend.modules.payroll.calc.PayrollInput.Segment;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/*
 Phiếu K5 (Trường chốt 25/11): lương hiệu suất tháng đầu vào làm. Chi bậc SENIOR, V = 4.500.000, N = 22.
 */
class PayrollFirstMonthTest {

    private static final PayrollParams P = PayrollParams.defaults();
    private static final YearMonth NOV = YearMonth.of(2026, 11);
    private static final String V = "4500000";

    private static PayrollResult calc(String paidDays, String kpi, String potential, boolean firstMonth) {
        BigDecimal w = new BigDecimal(paidDays);
        return PayrollCalculator.calculate(new PayrollInput(NOV, new BigDecimal("22"),
                List.of(new Segment(new BigDecimal("30000000"), BigDecimal.ZERO, BigDecimal.ZERO, w)),
                new BigDecimal("30000000"), 0, kpi == null ? null : new BigDecimal(kpi), new BigDecimal(potential),
                null, null, null, null, null, null, null, null, false, firstMonth), P);
    }

    private static boolean has(PayrollResult r, String code) {
        return r.warnings().stream().anyMatch(w -> w.code().equals(code));
    }

    @Test
    @DisplayName("K5-1 tháng đầu, 11/22 công, chưa KPI: 2.250.000 và KPI_FIRST_MONTH")
    void k5_1_firstMonthWithoutKpi() {
        PayrollResult r = calc("11", null, V, true);
        assertThat(r.line("PERFORMANCE").amount()).isEqualByComparingTo("2250000");
        assertThat(r.line("PERFORMANCE").explanation()).contains("tháng đầu").contains("11/22");
        assertThat(has(r, PayrollWarning.KPI_FIRST_MONTH)).isTrue();
        assertThat(has(r, PayrollWarning.KPI_MISSING)).isFalse();
    }

    @Test
    @DisplayName("K5-2 tháng đầu, 11/22 công, KPI 1,2: 2.700.000, không KPI_FIRST_MONTH")
    void k5_2_firstMonthWithKpi() {
        PayrollResult r = calc("11", "1.2", V, true);
        assertThat(r.line("PERFORMANCE").amount()).isEqualByComparingTo("2700000");
        assertThat(has(r, PayrollWarning.KPI_FIRST_MONTH)).isFalse();
    }

    @Test
    @DisplayName("K5-3 vào ngày đầu kỳ không phải tháng đầu: chưa KPI thì 0 và KPI_MISSING")
    void k5_3_hiredOnFirstDayIsAFullMonth() {
        LocalDate start = NOV.atDay(1);
        LocalDate end = NOV.atEndOfMonth();
        assertThat(PayrollInput.isFirstMonth(start, start, end)).isFalse();
        assertThat(PayrollInput.isFirstMonth(NOV.atDay(15), start, end)).isTrue();
        assertThat(PayrollInput.isFirstMonth(NOV.plusMonths(1).atDay(1), start, end)).isFalse();
        assertThat(PayrollInput.isFirstMonth(null, start, end)).isFalse();

        PayrollResult r = calc("22", null, V, false);
        assertThat(r.line("PERFORMANCE").amount()).isEqualByComparingTo("0");
        assertThat(has(r, PayrollWarning.KPI_MISSING)).isTrue();
    }

    @Test
    @DisplayName("K5-4 người cũ chưa KPI: 0 và KPI_MISSING như cũ")
    void k5_4_oldEmployeeWithoutKpi() {
        PayrollResult r = calc("20", null, V, false);
        assertThat(r.line("PERFORMANCE").amount()).isEqualByComparingTo("0");
        assertThat(has(r, PayrollWarning.KPI_MISSING)).isTrue();
        assertThat(has(r, PayrollWarning.KPI_FIRST_MONTH)).isFalse();
    }

    @Test
    @DisplayName("K5-5 người cũ KPI 0,9: 4.050.000, không nhân tỷ lệ công")
    void k5_5_oldEmployeeIsNotProrated() {
        PayrollResult r = calc("11", "0.9", V, false);
        assertThat(r.line("PERFORMANCE").amount()).isEqualByComparingTo("4050000");
    }

    @Test
    @DisplayName("K5-6 tháng đầu bậc INTERN (V = 0): không dòng PERFORMANCE, không cảnh báo KPI")
    void k5_6_internHasNoPerformanceLine() {
        PayrollResult r = calc("11", null, "0", true);
        assertThat(r.lines()).noneMatch(l -> l.code().equals("PERFORMANCE"));
        assertThat(has(r, PayrollWarning.KPI_FIRST_MONTH)).isFalse();
        assertThat(has(r, PayrollWarning.KPI_MISSING)).isFalse();
    }
}
