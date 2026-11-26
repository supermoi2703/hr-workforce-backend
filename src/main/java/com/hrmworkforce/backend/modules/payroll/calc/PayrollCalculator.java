package com.hrmworkforce.backend.modules.payroll.calc;

import com.hrmworkforce.backend.modules.payroll.calc.PayrollInput.Segment;
import com.hrmworkforce.backend.modules.payroll.calc.PayrollParams.Bracket;
import com.hrmworkforce.backend.modules.payroll.calc.PayrollResult.Line;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/*
 Lõi tính lương: hàm thuần, không đọc DB (docs/policies/payroll-formula.md; research_notes/dac-ta-luong-v1.md PR-01..16).
 Đại lượng trung gian giữ 12 chữ số thập phân, mỗi dòng phiếu làm tròn HALF_UP một lần.
 Giả định ngoài đặc tả:
  - W > N: cảnh báo và tính lương theo min(1, W/N) (PR-02);
  - OT tính trên lương cơ bản của đoạn lương cuối tháng (hợp đồng hiệu lực ngày cuối kỳ);
  - lương hiệu suất = R(phần biến đổi x hệ số KPI), không nhân W/N; hệ số null thì bằng 0 và có cảnh báo;
    riêng tháng đầu vào làm: nhân thêm W/N, chưa có hệ số thì dùng 1,0 và cảnh báo KPI_FIRST_MONTH (Trường chốt 25/11);
  - đối tượng miễn BH/thuế: thu nhập chịu thuế và tính thuế bằng 0, không có dòng SI_EMP/PIT.
 */
public final class PayrollCalculator {

    private static final int SCALE = 12;
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private PayrollCalculator() {
    }

    public static PayrollResult calculate(PayrollInput in, PayrollParams p) {
        List<Line> lines = new ArrayList<>();
        List<PayrollWarning> warnings = new ArrayList<>();
        BigDecimal n = in.standardDays();
        BigDecimal w = in.paidDays();
        BigDecimal factor = BigDecimal.ONE;
        if (w.compareTo(n) > 0) {
            warnings.add(PayrollWarning.of(PayrollWarning.W_GT_N, "w", w.stripTrailingZeros(), "n",
                    n.stripTrailingZeros()));
            factor = n.divide(w, SCALE, RoundingMode.HALF_UP);
        }

        BigDecimal basic = BigDecimal.ZERO;
        BigDecimal lunch = BigDecimal.ZERO;
        BigDecimal other = BigDecimal.ZERO;
        StringBuilder detail = new StringBuilder();
        for (Segment s : in.segments()) {
            BigDecimal days = s.paidDays().multiply(factor);
            basic = basic.add(prorate(s.baseSalary(), days, n, p));
            lunch = lunch.add(prorate(s.lunchAllowance(), days, n, p));
            other = other.add(prorate(s.otherAllowance(), days, n, p));
            if (in.segments().size() > 1) {
                detail.append(detail.length() == 0 ? " (" : " + ").append(plain(s.baseSalary())).append(" x ")
                        .append(plain(s.paidDays())).append("/").append(plain(n));
            }
        }
        if (detail.length() > 0) {
            detail.append(")");
        }
        Segment last = in.segments().get(in.segments().size() - 1);
        BigDecimal ratio = w.multiply(factor).divide(n, SCALE, RoundingMode.HALF_UP);
        String ratioText = "công " + plain(w) + "/" + plain(n);
        lines.add(new Line("BASIC", last.baseSalary(), ratio, basic, "Lương cơ bản theo " + ratioText + detail));
        lines.add(new Line("ALLOWANCE_LUNCH", last.lunchAllowance(), ratio, lunch, "Phụ cấp ăn trưa theo " + ratioText));
        lines.add(new Line("ALLOWANCE_OTHER", last.otherAllowance(), ratio, other, "Phụ cấp khác theo " + ratioText));

        BigDecimal perf = BigDecimal.ZERO;
        if (in.performancePotential().signum() > 0) {
            BigDecimal kpi = in.kpiFactor();
            if (kpi == null && in.firstMonth()) {
                kpi = BigDecimal.ONE;
                warnings.add(PayrollWarning.of(PayrollWarning.KPI_FIRST_MONTH));
            }
            BigDecimal rate = kpi;
            String note = "Lương hiệu suất = phần biến đổi x hệ số KPI";
            if (kpi == null) {
                warnings.add(PayrollWarning.of(PayrollWarning.KPI_MISSING));
            } else {
                // Tháng đầu: cùng tỷ lệ công với dòng lương cơ bản (đã chặn W > N).
                if (in.firstMonth()) {
                    rate = kpi.multiply(ratio);
                    note = "Lương hiệu suất tháng đầu = phần biến đổi x hệ số KPI " + plain(kpi) + " x " + ratioText;
                }
                perf = round(in.performancePotential().multiply(rate), p);
            }
            lines.add(new Line("PERFORMANCE", in.performancePotential(), rate, perf, note));
        }

        // OT trên lương cơ bản của đoạn cuối: đơn giá giờ = L / (N x giờ/ngày), không làm tròn.
        BigDecimal hourly = last.baseSalary().divide(n.multiply(p.hoursPerDay()), SCALE, RoundingMode.HALF_UP);
        BigDecimal otTotal = BigDecimal.ZERO;
        BigDecimal otExempt = BigDecimal.ZERO;
        BigDecimal otHours = in.otNormalHours().add(in.otWeeklyOffHours()).add(in.otHolidayHours())
                .add(in.otNightNormalHours()).add(in.otNightWeeklyOffHours()).add(in.otNightHolidayHours());
        // Giờ đêm là dòng riêng với hệ số đêm (đã gồm phụ cấp đêm); phần miễn thuế = tiền OT - tiền giờ thường.
        Object[][] ots = {
                {"OT_NORMAL", in.otNormalHours(), p.otNormalRate(), "ngày thường"},
                {"OT_WEEKLY_OFF", in.otWeeklyOffHours(), p.otWeeklyOffRate(), "ngày nghỉ tuần"},
                {"OT_HOLIDAY", in.otHolidayHours(), p.otHolidayRate(), "ngày lễ"},
                {"OT_NIGHT_NORMAL", in.otNightNormalHours(), p.otNightNormalRate(), "đêm ngày thường"},
                {"OT_NIGHT_WEEKLY_OFF", in.otNightWeeklyOffHours(), p.otNightWeeklyOffRate(), "đêm ngày nghỉ tuần"},
                {"OT_NIGHT_HOLIDAY", in.otNightHolidayHours(), p.otNightHolidayRate(), "đêm ngày lễ"}};
        for (Object[] o : ots) {
            BigDecimal hours = (BigDecimal) o[1];
            if (hours.signum() <= 0) {
                continue;
            }
            BigDecimal k = (BigDecimal) o[2];
            BigDecimal amount = round(hours.multiply(hourly).multiply(k), p);
            otTotal = otTotal.add(amount);
            otExempt = otExempt.add(amount.subtract(round(hours.multiply(hourly), p)));
            lines.add(new Line((String) o[0], hourly, k, amount,
                    "OT " + o[3] + ": " + plain(hours) + " giờ x đơn giá giờ x " + plain(k.multiply(HUNDRED)) + "%"));
        }
        if (otHours.compareTo(p.otMonthlyHourCap()) > 0) {
            warnings.add(PayrollWarning.of(PayrollWarning.OT_MONTH_CAP, "hours", otHours.stripTrailingZeros(), "cap",
                    p.otMonthlyHourCap().stripTrailingZeros()));
        }

        if (in.bonus().signum() != 0) {
            lines.add(new Line("BONUS", null, null, in.bonus(), "Thưởng nhập tay, chịu thuế, không tính BH"));
        }
        if (in.adjust().signum() != 0) {
            lines.add(new Line("ADJUST", null, null, in.adjust(),
                    in.adjust().signum() > 0 ? "Truy lĩnh kỳ trước" : "Truy thu kỳ trước"));
        }

        BigDecimal blockA = basic.add(lunch).add(other).add(perf);
        BigDecimal blockB = in.bonus().add(otTotal);
        BigDecimal gross = blockA.add(blockB).add(in.adjust());

        BigDecimal si = BigDecimal.ZERO;
        BigDecimal taxable = BigDecimal.ZERO;
        BigDecimal taxBase = BigDecimal.ZERO;
        BigDecimal pit = BigDecimal.ZERO;
        if (in.exemptFromInsuranceAndTax()) {
            lines.add(new Line("EXEMPT_NOTE", null, null, BigDecimal.ZERO, "Không khấu trừ, tự khai"));
        } else {
            BigDecimal floor = in.insuranceSalary().max(p.regionMinWage());
            BigDecimal b1 = floor.min(p.socialHealthCap());
            BigDecimal b2 = floor.min(p.unemploymentCap());
            BigDecimal bhxh = round(b1.multiply(p.rateSocial()), p);
            BigDecimal bhyt = round(b1.multiply(p.rateHealth()), p);
            BigDecimal bhtn = round(b2.multiply(p.rateUnemployment()), p);
            si = bhxh.add(bhyt).add(bhtn);
            lines.add(new Line("SI_EMP", b1, p.rateSocial().add(p.rateHealth()), bhxh.add(bhyt),
                    "BHXH + BHYT người lao động trên lương đóng đã kẹp sàn/trần"));
            lines.add(new Line("UI_EMP", b2, p.rateUnemployment(), bhtn, "BHTN người lao động"));

            taxable = gross.subtract(lunch.min(p.lunchExemptCap())).subtract(otExempt);
            taxBase = taxable.subtract(p.personalDeduction())
                    .subtract(p.dependentDeduction().multiply(BigDecimal.valueOf(in.dependents())))
                    .subtract(si).max(BigDecimal.ZERO);
            pit = round(progressive(taxBase, p), p);
            lines.add(new Line("PIT", taxBase, null, pit, "Thuế TNCN lũy tiến từng phần trên thu nhập tính thuế"));
        }
        BigDecimal net = gross.subtract(si).subtract(pit);
        if (net.signum() < 0) {
            warnings.add(PayrollWarning.of(PayrollWarning.NET_NEGATIVE));
        } else if (net.compareTo(p.regionMinWage()) < 0) {
            warnings.add(PayrollWarning.of(PayrollWarning.NET_BELOW_MIN_WAGE));
        }
        return new PayrollResult(lines, blockA, blockB, gross, si, taxable, taxBase, pit, net, warnings);
    }

    private static BigDecimal prorate(BigDecimal amount, BigDecimal days, BigDecimal n, PayrollParams p) {
        return round(amount.multiply(days).divide(n, SCALE, RoundingMode.HALF_UP), p);
    }

    private static BigDecimal progressive(BigDecimal base, PayrollParams p) {
        BigDecimal sum = BigDecimal.ZERO;
        BigDecimal lower = BigDecimal.ZERO;
        for (Bracket b : p.brackets()) {
            BigDecimal top = b.upTo() == null ? base : base.min(b.upTo());
            BigDecimal part = top.subtract(lower).max(BigDecimal.ZERO);
            sum = sum.add(part.multiply(b.rate()));
            if (b.upTo() == null) {
                break;
            }
            lower = b.upTo();
        }
        return sum;
    }

    private static BigDecimal round(BigDecimal x, PayrollParams p) {
        return x.divide(p.roundUnit(), 0, RoundingMode.HALF_UP).multiply(p.roundUnit());
    }

    private static String plain(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString();
    }
}
