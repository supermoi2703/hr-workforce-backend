package com.hrmworkforce.backend.modules.kpi.calc;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.List;

/*
 Hệ số KPI máy tính của một người trong một tháng (ot-kpi.md mục 2.2, 2.3; luong-kpi-cong-giao-tiep.md mục 3).
 Hàm thuần, không đọc DB, không Spring.
  - Đúng hạn = giờ mốc của task đúng hạn / giờ mốc của mọi task được tính (trọng số là giờ, không đếm task). Tổng giờ
    mốc bằng 0 (không có task có hạn) thì thiếu thành phần này.
  - Chuyên cần = W / N (công hưởng lương / ngày công chuẩn). N không có hoặc bằng 0 thì thiếu.
  - Điểm thành phần = min(tỷ lệ / mức đạt, trần tiêu chí). Mức đạt là điểm cho 1,0: dưới thì giảm theo tỷ lệ, trên thì
    tăng tới trần.
  - PM chấm: điểm 1..5 đổi qua kpi.rating_factor_*, trung bình theo giờ mốc của task đã xong ở từng dự án. Mọi trọng số
    bằng 0 thì lấy trung bình thường. Không có điểm nào thì thiếu.
  - Hệ số = tổng (trọng số x điểm) / tổng trọng số của các thành phần có mặt (thiếu thì chia lại trọng số), kẹp ở trần
    chung, làm tròn 3 chữ số (HALF_UP), dưới ngưỡng thì 0. Không thành phần nào có mặt thì hệ số null.
 Tỷ lệ và điểm trả về làm tròn 4 chữ số; hệ số và phần đóng góp tính từ số chưa làm tròn.
 */
public final class KpiCalculator {

    public static final int SCORE_SCALE = 4;
    public static final int COEFFICIENT_SCALE = 3;
    private static final MathContext MC = MathContext.DECIMAL64;

    private KpiCalculator() {
    }

    // Một task được tính: giờ mốc (phút, null = không có ước lượng, tính 0) và đúng hạn hay không.
    public record TaskInput(Integer baselineMinutes, boolean onTime) {
    }

    // Điểm PM của một dự án (1..5) và trọng số: phút mốc của task đã xong ở dự án đó.
    public record RatingInput(int rating, long weightMinutes) {
    }

    /*
     Kết quả. Thành phần null = thiếu. Phần đóng góp (đã chia lại trọng số) làm tròn 3 chữ số, để hiển thị: tổng của
     chúng có thể lệch hệ số một phần nghìn do làm tròn.
     */
    public record KpiResult(int taskMinutes, int onTimeMinutes, BigDecimal onTimeRatio, BigDecimal onTimeScore,
                            BigDecimal attendanceRatio, BigDecimal attendanceScore, BigDecimal ratingScore,
                            BigDecimal onTimeContribution, BigDecimal attendanceContribution,
                            BigDecimal ratingContribution, BigDecimal coefficient) {
    }

    public static KpiResult calculate(Collection<TaskInput> tasks, BigDecimal paidUnits, Integer standardDays,
                                      Collection<RatingInput> ratings, KpiParams params) {
        int total = 0;
        int onTime = 0;
        for (TaskInput task : tasks) {
            int minutes = task.baselineMinutes() == null ? 0 : Math.max(0, task.baselineMinutes());
            total += minutes;
            if (task.onTime()) {
                onTime += minutes;
            }
        }
        BigDecimal onTimeRatio = total == 0 ? null
                : BigDecimal.valueOf(onTime).divide(BigDecimal.valueOf(total), MC);
        BigDecimal onTimeScore = score(onTimeRatio, params.targetOnTime(), params.criterionCap());

        BigDecimal attendanceRatio = standardDays == null || standardDays <= 0 ? null
                : (paidUnits == null ? BigDecimal.ZERO : paidUnits).divide(BigDecimal.valueOf(standardDays), MC);
        BigDecimal attendanceScore = score(attendanceRatio, params.targetAttendance(), params.criterionCap());

        BigDecimal ratingScore = ratingScore(ratings, params);

        List<BigDecimal> weights = List.of(
                onTimeScore == null ? BigDecimal.ZERO : params.weightOnTime(),
                attendanceScore == null ? BigDecimal.ZERO : params.weightAttendance(),
                ratingScore == null ? BigDecimal.ZERO : params.weightRating());
        BigDecimal weightSum = weights.stream().reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal onTimePart = part(weights.get(0), onTimeScore, weightSum);
        BigDecimal attendancePart = part(weights.get(1), attendanceScore, weightSum);
        BigDecimal ratingPart = part(weights.get(2), ratingScore, weightSum);
        BigDecimal coefficient = null;
        if (weightSum.signum() > 0) {
            BigDecimal raw = onTimePart.add(attendancePart).add(ratingPart).min(params.overallCap());
            coefficient = raw.setScale(COEFFICIENT_SCALE, RoundingMode.HALF_UP);
            if (coefficient.compareTo(params.minThreshold()) < 0) {
                coefficient = BigDecimal.ZERO.setScale(COEFFICIENT_SCALE);
            }
        }
        return new KpiResult(total, onTime, round(onTimeRatio), round(onTimeScore), round(attendanceRatio),
                round(attendanceScore), round(ratingScore), shown(onTimeScore, onTimePart),
                shown(attendanceScore, attendancePart), shown(ratingScore, ratingPart), coefficient);
    }

    private static BigDecimal score(BigDecimal ratio, BigDecimal target, BigDecimal cap) {
        return ratio == null ? null : ratio.divide(target, MC).min(cap);
    }

    private static BigDecimal ratingScore(Collection<RatingInput> ratings, KpiParams params) {
        if (ratings.isEmpty()) {
            return null;
        }
        long weightSum = ratings.stream().mapToLong(r -> Math.max(0, r.weightMinutes())).sum();
        BigDecimal sum = BigDecimal.ZERO;
        for (RatingInput rating : ratings) {
            BigDecimal factor = params.factorOf(rating.rating());
            sum = sum.add(weightSum == 0 ? factor : factor.multiply(BigDecimal.valueOf(Math.max(0, rating.weightMinutes()))));
        }
        return sum.divide(BigDecimal.valueOf(weightSum == 0 ? ratings.size() : weightSum), MC);
    }

    private static BigDecimal part(BigDecimal weight, BigDecimal score, BigDecimal weightSum) {
        if (score == null || weightSum.signum() == 0) {
            return BigDecimal.ZERO;
        }
        return weight.multiply(score, MC).divide(weightSum, MC);
    }

    private static BigDecimal shown(BigDecimal score, BigDecimal part) {
        return score == null ? null : part.setScale(COEFFICIENT_SCALE, RoundingMode.HALF_UP);
    }

    private static BigDecimal round(BigDecimal value) {
        return value == null ? null : value.setScale(SCORE_SCALE, RoundingMode.HALF_UP);
    }
}
