package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetCalculator.Input;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/*
 Công theo tỷ lệ giờ có mặt (đặc tả TS-57..TS-60). Lớp tĩnh, chỉ tính bằng số nguyên giây rồi chia một lần để làm
 tròn, không dùng double.
  - H (requiredSeconds): khung phải làm trừ phần trùng nghỉ trưa 12:00–13:00;
  - E (effectiveSeconds): phần giao của [vào, ra] với khung phải làm, trừ nghỉ trưa; đến sớm / về muộn không cộng.
 */
public final class PaidUnitsRule {

    // Chế độ và bước làm tròn công. Mặc định gần nhất 0,1, HALF_UP (TS-59).
    public record Rounding(RoundingMode mode, BigDecimal step) {

        public static final Rounding DEFAULT = new Rounding(RoundingMode.HALF_UP, new BigDecimal("0.1"));

        public Rounding {
            if (mode == null || step == null || step.signum() <= 0) {
                throw new IllegalArgumentException("Rounding needs a mode and a positive step");
            }
        }
    }

    private PaidUnitsRule() {
    }

    // Công của buổi làm = share · min(1, E / H), làm tròn theo input.rounding(). share = 1 (cả ngày) hoặc 0,5 (nửa ngày).
    static BigDecimal workUnits(Input in, LocalTime start, LocalTime end, BigDecimal share) {
        long h = requiredSeconds(start, end);
        long e = effectiveSeconds(in.day(), in.zone(), in.firstIn(), in.lastOut(), start, end);
        return units(e, h, share, in.rounding());
    }

    public static long requiredSeconds(LocalTime start, LocalTime end) {
        long frame = Duration.between(start, end).toSeconds();
        long lunch = overlapSeconds(start.atDate(LocalDate.EPOCH), end.atDate(LocalDate.EPOCH),
                WorkSchedule.LUNCH_START.atDate(LocalDate.EPOCH), WorkSchedule.LUNCH_END.atDate(LocalDate.EPOCH));
        return Math.max(0, frame - lunch);
    }

    public static long effectiveSeconds(LocalDate day, ZoneId zone, Instant in, Instant out, LocalTime start,
                                        LocalTime end) {
        LocalDateTime from = LocalDateTime.ofInstant(in, zone).truncatedTo(ChronoUnit.SECONDS);
        LocalDateTime to = LocalDateTime.ofInstant(out, zone).truncatedTo(ChronoUnit.SECONDS);
        LocalDateTime frameFrom = day.atTime(start);
        LocalDateTime frameTo = day.atTime(end);
        LocalDateTime a = from.isAfter(frameFrom) ? from : frameFrom;
        LocalDateTime b = to.isBefore(frameTo) ? to : frameTo;
        if (!b.isAfter(a)) {
            return 0;
        }
        long lunch = overlapSeconds(a, b, day.atTime(WorkSchedule.LUNCH_START), day.atTime(WorkSchedule.LUNCH_END));
        return Math.max(0, Duration.between(a, b).toSeconds() - lunch);
    }

    // (share · min(e, h)) / (h · step) làm tròn đúng một lần thành số nguyên, rồi nhân lại với step.
    public static BigDecimal units(long e, long h, BigDecimal share, Rounding rounding) {
        if (h <= 0 || e <= 0) {
            return BigDecimal.ZERO.setScale(rounding.step().scale());
        }
        BigDecimal numerator = share.multiply(BigDecimal.valueOf(Math.min(e, h)));
        BigDecimal denominator = BigDecimal.valueOf(h).multiply(rounding.step());
        return numerator.divide(denominator, 0, rounding.mode()).multiply(rounding.step());
    }

    private static long overlapSeconds(LocalDateTime aFrom, LocalDateTime aTo, LocalDateTime bFrom, LocalDateTime bTo) {
        LocalDateTime s = aFrom.isAfter(bFrom) ? aFrom : bFrom;
        LocalDateTime t = aTo.isBefore(bTo) ? aTo : bTo;
        return t.isAfter(s) ? Duration.between(s, t).toSeconds() : 0;
    }
}
