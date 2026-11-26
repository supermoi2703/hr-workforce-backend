package com.hrmworkforce.backend.modules.payroll.calc;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;

/*
 Đầu vào tính lương của một nhân viên trong một kỳ (snapshot, không đọc DB).
  - segments: mỗi đoạn lương hiệu lực trong tháng; công hưởng lương W = tổng công các đoạn;
  - kpiFactor null = chưa có hệ số KPI đã khóa (lương hiệu suất = 0, kèm cảnh báo);
  - giờ OT: phần ban ngày và phần ban đêm (22:00-06:00) tách riêng theo ba loại ngày;
  - adjust có dấu (dương truy lĩnh, âm truy thu);
  - exemptFromInsuranceAndTax: thực tập, HĐ dịch vụ (không khấu trừ BH, thuế; tự khai);
  - firstMonth: vào làm trong kỳ (sau ngày đầu kỳ): lương hiệu suất nhân thêm W/N, chưa có KPI thì hệ số 1,0.
 */
public record PayrollInput(
        YearMonth period, BigDecimal standardDays, List<Segment> segments, BigDecimal insuranceSalary,
        int dependents, BigDecimal kpiFactor, BigDecimal performancePotential,
        BigDecimal otNormalHours, BigDecimal otWeeklyOffHours, BigDecimal otHolidayHours,
        BigDecimal otNightNormalHours, BigDecimal otNightWeeklyOffHours, BigDecimal otNightHolidayHours,
        BigDecimal bonus, BigDecimal adjust, boolean exemptFromInsuranceAndTax, boolean firstMonth) {

    public record Segment(BigDecimal baseSalary, BigDecimal lunchAllowance, BigDecimal otherAllowance,
                          BigDecimal paidDays) {

        public Segment {
            baseSalary = zeroIfNull(baseSalary);
            lunchAllowance = zeroIfNull(lunchAllowance);
            otherAllowance = zeroIfNull(otherAllowance);
            paidDays = zeroIfNull(paidDays);
        }
    }

    // Người không vào làm trong kỳ (giữ chữ ký cũ cho nơi gọi không quan tâm tháng đầu).
    public PayrollInput(YearMonth period, BigDecimal standardDays, List<Segment> segments, BigDecimal insuranceSalary,
                        int dependents, BigDecimal kpiFactor, BigDecimal performancePotential,
                        BigDecimal otNormalHours, BigDecimal otWeeklyOffHours, BigDecimal otHolidayHours,
                        BigDecimal otNightNormalHours, BigDecimal otNightWeeklyOffHours, BigDecimal otNightHolidayHours,
                        BigDecimal bonus, BigDecimal adjust, boolean exemptFromInsuranceAndTax) {
        this(period, standardDays, segments, insuranceSalary, dependents, kpiFactor, performancePotential,
                otNormalHours, otWeeklyOffHours, otHolidayHours, otNightNormalHours, otNightWeeklyOffHours,
                otNightHolidayHours, bonus, adjust, exemptFromInsuranceAndTax, false);
    }

    public PayrollInput {
        if (standardDays == null || standardDays.signum() <= 0) {
            throw new IllegalArgumentException("Ngày công chuẩn N phải > 0");
        }
        if (segments == null || segments.isEmpty()) {
            throw new IllegalArgumentException("Cần ít nhất một đoạn lương");
        }
        segments = List.copyOf(segments);
        insuranceSalary = zeroIfNull(insuranceSalary);
        performancePotential = zeroIfNull(performancePotential);
        otNormalHours = zeroIfNull(otNormalHours);
        otWeeklyOffHours = zeroIfNull(otWeeklyOffHours);
        otHolidayHours = zeroIfNull(otHolidayHours);
        otNightNormalHours = zeroIfNull(otNightNormalHours);
        otNightWeeklyOffHours = zeroIfNull(otNightWeeklyOffHours);
        otNightHolidayHours = zeroIfNull(otNightHolidayHours);
        bonus = zeroIfNull(bonus);
        adjust = zeroIfNull(adjust);
    }

    // Công hưởng lương W của cả tháng.
    public BigDecimal paidDays() {
        return segments.stream().map(Segment::paidDays).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    // Tháng đầu = ngày vào làm nằm trong kỳ và sau ngày đầu kỳ (vào ngày đầu kỳ coi như đủ tháng).
    public static boolean isFirstMonth(LocalDate hireDate, LocalDate periodStart, LocalDate periodEnd) {
        return hireDate != null && hireDate.isAfter(periodStart) && !hireDate.isAfter(periodEnd);
    }

    private static BigDecimal zeroIfNull(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }
}
