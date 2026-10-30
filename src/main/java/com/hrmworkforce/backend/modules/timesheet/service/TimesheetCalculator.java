package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/*
 Tính công một ngày từ lịch áp dụng và lần chấm đầu / cuối. Không đọc DB để test được từng luật
 (docs/policies/attendance.md mục 4, 5):
  - so đến giây: vào sau giờ bắt đầu 1 giây là muộn; số phút muộn / sớm làm tròn lên;
  - ở lại muộn không bù đi muộn; giờ đã làm không tính 12:00–13:00.
 Chưa xét đơn nghỉ, WFH, giải trình (việc 2.5) và sự cố.
 */
public final class TimesheetCalculator {

    private TimesheetCalculator() {
    }

    // punchCount = 0 thì firstIn / lastOut null.
    public record Input(LocalDate day, LocalDate today, WorkSchedule schedule, Instant firstIn, Instant lastOut,
                        long punchCount, ZoneId zone) {
    }

    public record Result(TimesheetStatus status, int lateMinutes, int earlyMinutes, int workedMinutes,
                         BigDecimal paidUnits) {
    }

    public static Result compute(Input in) {
        WorkSchedule schedule = in.schedule();
        int worked = in.punchCount() >= 2 ? workedMinutes(in) : 0;
        switch (schedule.dayType()) {
            case HOLIDAY -> {
                return new Result(TimesheetStatus.HOLIDAY, 0, 0, worked, BigDecimal.ONE);
            }
            case WEEKLY_OFF -> {
                return new Result(TimesheetStatus.OFF, 0, 0, worked, BigDecimal.ZERO);
            }
            case WORKING_DAY -> {
                return workingDay(in, worked);
            }
        }
        throw new IllegalStateException("Unknown day type " + schedule.dayType());
    }

    private static Result workingDay(Input in, int worked) {
        boolean past = in.day().isBefore(in.today());
        if (in.punchCount() == 0) {
            return new Result(past ? TimesheetStatus.ABSENT : TimesheetStatus.UPCOMING, 0, 0, 0, BigDecimal.ZERO);
        }
        int late = lateMinutes(in);
        if (in.punchCount() == 1) {
            // TODO(2.5): thiếu giờ ra có được tính công khi chưa giải trình không — chưa chốt, tạm tính 0.
            return new Result(past ? TimesheetStatus.MISSING_OUT : TimesheetStatus.IN_PROGRESS, late, 0, 0,
                    BigDecimal.ZERO);
        }
        int early = earlyMinutes(in);
        TimesheetStatus status = late > 0 && early > 0 ? TimesheetStatus.LATE_EARLY
                : late > 0 ? TimesheetStatus.LATE
                : early > 0 ? TimesheetStatus.EARLY
                : TimesheetStatus.WORK;
        return new Result(status, late, early, worked, BigDecimal.ONE);
    }

    static int lateMinutes(Input in) {
        LocalDateTime start = in.day().atTime(in.schedule().morningStart());
        return minutesRoundedUp(start, local(in.firstIn(), in.zone()));
    }

    static int earlyMinutes(Input in) {
        LocalDateTime end = in.day().atTime(in.schedule().afternoonEnd());
        return minutesRoundedUp(local(in.lastOut(), in.zone()), end);
    }

    // Từ vào tới ra, trừ phần trùng giờ nghỉ trưa.
    static int workedMinutes(Input in) {
        LocalDateTime from = local(in.firstIn(), in.zone());
        LocalDateTime to = local(in.lastOut(), in.zone());
        long total = Duration.between(from, to).toMinutes();
        long lunch = overlapMinutes(from, to, in.day().atTime(WorkSchedule.LUNCH_START),
                in.day().atTime(WorkSchedule.LUNCH_END));
        return (int) Math.max(0, total - lunch);
    }

    // Số phút (làm tròn lên) mà "to" muộn hơn "from"; 0 nếu không muộn. Bỏ phần lẻ dưới giây.
    private static int minutesRoundedUp(LocalDateTime from, LocalDateTime to) {
        long seconds = Duration.between(from.truncatedTo(ChronoUnit.SECONDS), to.truncatedTo(ChronoUnit.SECONDS))
                .toSeconds();
        return seconds <= 0 ? 0 : (int) ((seconds + 59) / 60);
    }

    private static long overlapMinutes(LocalDateTime aFrom, LocalDateTime aTo, LocalDateTime bFrom, LocalDateTime bTo) {
        LocalDateTime start = aFrom.isAfter(bFrom) ? aFrom : bFrom;
        LocalDateTime end = aTo.isBefore(bTo) ? aTo : bTo;
        return end.isAfter(start) ? Duration.between(start, end).toMinutes() : 0;
    }

    private static LocalDateTime local(Instant instant, ZoneId zone) {
        return LocalDateTime.ofInstant(instant, zone);
    }
}
