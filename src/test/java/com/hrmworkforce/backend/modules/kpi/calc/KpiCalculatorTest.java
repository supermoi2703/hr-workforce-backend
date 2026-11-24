package com.hrmworkforce.backend.modules.kpi.calc;

import com.hrmworkforce.backend.modules.kpi.calc.KpiCalculator.KpiResult;
import com.hrmworkforce.backend.modules.kpi.calc.KpiCalculator.RatingInput;
import com.hrmworkforce.backend.modules.kpi.calc.KpiCalculator.TaskInput;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/*
 Kịch bản từ đặc tả (ot-kpi.md mục 2.2, 2.3, mục 6 T14, T15; phiếu kpi.md "Đã chốt thêm 24/11 chiều"). Tham số là mặc
 định của phiếu: trọng số 0,5 / 0,2 / 0,3, mức đạt 0,95, trần tiêu chí 1,2, trần chung 1,5, ngưỡng dưới 0,5, hệ số
 chấm 0,6 / 0,8 / 1,0 / 1,1 / 1,2.
 */
class KpiCalculatorTest {

    private static final KpiParams DEFAULTS = params("1.5", "0.95", "1.2");

    @Test
    void anReproducesTheWorkedExample() {
        // An: 40 / 50 giờ mốc đúng hạn, công 22 / 23, PM chấm 4 ở HRM (26 giờ) và 5 ở MINHLONG (20 giờ)
        KpiResult result = KpiCalculator.calculate(
                List.of(task(30, true), task(10, true), task(10, false)), new BigDecimal("22"), 23,
                List.of(new RatingInput(4, 26 * 60), new RatingInput(5, 20 * 60)), DEFAULTS);

        assertThat(result.taskMinutes()).isEqualTo(3000);
        assertThat(result.onTimeMinutes()).isEqualTo(2400);
        assertThat(result.onTimeRatio()).isEqualByComparingTo("0.8000");
        assertThat(result.onTimeContribution()).isEqualByComparingTo("0.421");
        assertThat(result.attendanceContribution()).isEqualByComparingTo("0.201");
        assertThat(result.ratingScore()).isEqualByComparingTo("1.1435");
        assertThat(result.ratingContribution()).isEqualByComparingTo("0.343");
        assertThat(result.coefficient()).isEqualByComparingTo("0.965").hasScaleOf(3);
    }

    // Chỉ đổi phần kịp hạn, các phần khác ở đúng mức đạt: lười 10% mất khoảng 0,05 hệ số
    @ParameterizedTest
    @CsvSource({"90, 0.474", "95, 0.500", "100, 0.526"})
    void onTimeBelowTheTargetLowersTheScoreInProportion(int percentOnTime, String contribution) {
        KpiResult result = KpiCalculator.calculate(
                List.of(new TaskInput(percentOnTime * 60, true), new TaskInput((100 - percentOnTime) * 60, false)),
                new BigDecimal("19"), 20, List.of(new RatingInput(3, 600)), DEFAULTS);

        assertThat(result.onTimeContribution()).isEqualByComparingTo(contribution);
    }

    @Test
    void t14OnTimeRatioWeighsBaselineHoursNotTaskCount() {
        KpiResult result = KpiCalculator.calculate(List.of(task(10, true), task(30, false)), new BigDecimal("20"), 20,
                List.of(), DEFAULTS);

        assertThat(result.onTimeRatio()).isEqualByComparingTo("0.25");
    }

    @Test
    void t15OnlyAttendanceAtTheTargetGivesOne() {
        // Không task, không điểm PM: chỉ còn chuyên cần, trọng số chia lại thành 1
        KpiResult result = KpiCalculator.calculate(List.of(), new BigDecimal("19"), 20, List.of(), DEFAULTS);

        assertThat(result.onTimeRatio()).isNull();
        assertThat(result.ratingScore()).isNull();
        assertThat(result.attendanceScore()).isEqualByComparingTo("1.0000");
        assertThat(result.coefficient()).isEqualByComparingTo("1.000");
    }

    @Test
    void fullAttendanceAloneIsAboveOneBecauseTheTargetIsNinetyFivePercent() {
        KpiResult result = KpiCalculator.calculate(List.of(), new BigDecimal("20"), 20, List.of(), DEFAULTS);

        assertThat(result.coefficient()).isEqualByComparingTo("1.053");
    }

    @Test
    void aMissingRatingSharesItsWeightWithTheOtherParts() {
        // Đúng hạn 100% (1,0526), chuyên cần đúng mức đạt (1,0): (0,5 x 1,0526 + 0,2 x 1,0) / 0,7
        KpiResult result = KpiCalculator.calculate(List.of(task(8, true)), new BigDecimal("19"), 20, List.of(),
                DEFAULTS);

        assertThat(result.onTimeContribution()).isEqualByComparingTo("0.752");
        assertThat(result.attendanceContribution()).isEqualByComparingTo("0.286");
        assertThat(result.ratingContribution()).isNull();
        assertThat(result.coefficient()).isEqualByComparingTo("1.038");
    }

    @Test
    void tasksWithoutHoursLeaveOnTimeOut() {
        KpiResult result = KpiCalculator.calculate(List.of(new TaskInput(null, false), new TaskInput(0, true)),
                new BigDecimal("19"), 20, List.of(), DEFAULTS);

        assertThat(result.taskMinutes()).isZero();
        assertThat(result.onTimeRatio()).isNull();
        assertThat(result.coefficient()).isEqualByComparingTo("1.000");
    }

    @Test
    void eachCriterionStopsAtItsCap() {
        // Mức đạt 0,8: đúng hạn 100% cho 1,25 nhưng kẹp ở 1,2
        KpiResult result = KpiCalculator.calculate(List.of(task(8, true)), new BigDecimal("20"), 20,
                List.of(new RatingInput(5, 480)), params("1.5", "0.8", "1.2"));

        assertThat(result.onTimeScore()).isEqualByComparingTo("1.2000");
        assertThat(result.attendanceScore()).isEqualByComparingTo("1.2000");
        assertThat(result.coefficient()).isEqualByComparingTo("1.200");
    }

    @Test
    void theCoefficientStopsAtTheOverallCap() {
        KpiResult result = KpiCalculator.calculate(List.of(task(8, true)), new BigDecimal("20"), 20,
                List.of(new RatingInput(5, 480)), params("1.1", "0.8", "1.2"));

        assertThat(result.coefficient()).isEqualByComparingTo("1.100");
    }

    @Test
    void belowTheThresholdTheCoefficientIsZero() {
        // 0,5 x 0,3158 + 0,2 x 0,5263 + 0,3 x 0,6 = 0,443 < 0,5
        KpiResult result = KpiCalculator.calculate(List.of(task(3, true), task(7, false)), new BigDecimal("10"), 20,
                List.of(new RatingInput(1, 600)), DEFAULTS);

        assertThat(result.onTimeContribution().add(result.attendanceContribution()).add(result.ratingContribution()))
                .isEqualByComparingTo("0.443");
        assertThat(result.coefficient()).isEqualByComparingTo("0.000");
    }

    @Test
    void ratingsWithoutDoneHoursAverageEvenly() {
        KpiResult result = KpiCalculator.calculate(List.of(), null, null,
                List.of(new RatingInput(2, 0), new RatingInput(4, 0)), DEFAULTS);

        assertThat(result.attendanceRatio()).isNull();
        assertThat(result.ratingScore()).isEqualByComparingTo("0.9500");
        assertThat(result.coefficient()).isEqualByComparingTo("0.950");
    }

    @Test
    void nothingToMeasureGivesNoCoefficient() {
        KpiResult result = KpiCalculator.calculate(List.of(), BigDecimal.ZERO, 0, List.of(), DEFAULTS);

        assertThat(result.coefficient()).isNull();
    }

    private static TaskInput task(int hours, boolean onTime) {
        return new TaskInput(hours * 60, onTime);
    }

    private static KpiParams params(String overallCap, String target, String criterionCap) {
        return new KpiParams(new BigDecimal("0.5"), new BigDecimal("0.2"), new BigDecimal("0.3"),
                new BigDecimal(target), new BigDecimal(target), new BigDecimal(criterionCap),
                new BigDecimal(overallCap), new BigDecimal("0.5"),
                List.of(new BigDecimal("0.6"), new BigDecimal("0.8"), new BigDecimal("1.0"), new BigDecimal("1.1"),
                        new BigDecimal("1.2")));
    }
}
