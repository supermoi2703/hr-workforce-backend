package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;
import com.hrmworkforce.backend.modules.timesheet.service.PaidUnitsRule.Rounding;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

/*
 Tính công một ngày từ lịch áp dụng, đơn nghỉ / WFH đã duyệt và lần chấm đầu / cuối. Không đọc DB để test được từng
 luật (docs/policies/attendance.md mục 4, 5; leave.md mục 3; remote-work.md mục 8).
 Thứ tự: ngày lễ > nghỉ tuần > nghỉ cả ngày > WFH > lần chấm.
  - so đến giây: vào sau giờ bắt đầu 1 giây là muộn; số phút muộn / sớm làm tròn lên;
  - ở lại muộn không bù đi muộn; giờ đã làm không tính 12:00–13:00;
  - nghỉ nửa ngày: chỉ xét buổi còn lại (nghỉ sáng → làm 13:00 tới giờ kết thúc; nghỉ chiều → làm từ giờ bắt đầu tới
    12:00). Công = 0,5 của buổi làm (khi đủ lần chấm) + phần có lương của buổi nghỉ;
  - WFH: một lần vào và một lần ra trong ngày, đúng giờ như ngày thường. Đủ thì REMOTE; hai lần chấm cách nhau chưa đủ
    remoteMinSpanPercent của khung giờ thì coi như thiếu giờ ra. Tắt remoteRequiresPunch thì REMOTE không cần chấm.
 Chưa xét giải trình (việc 2.5) và sự cố.
 */
public final class TimesheetCalculator {

    private static final BigDecimal HALF = new BigDecimal("0.5");

    private TimesheetCalculator() {
    }

    // punchCount = 0 thì firstIn / lastOut null. leave null = không có đơn nghỉ đã duyệt; remote null = không có WFH.
    public record Input(LocalDate day, LocalDate today, WorkSchedule schedule, Instant firstIn, Instant lastOut,
                        long punchCount, ZoneId zone, LeaveDay leave, LeavePart remote, boolean remoteRequiresPunch,
                        int remoteMinSpanPercent, Rounding rounding, int officeMinSpanPercent) {

        public Input {
            rounding = rounding == null ? Rounding.DEFAULT : rounding;
        }

        public Input(LocalDate day, LocalDate today, WorkSchedule schedule, Instant firstIn, Instant lastOut,
                     long punchCount, ZoneId zone, LeaveDay leave, LeavePart remote, boolean remoteRequiresPunch,
                     int remoteMinSpanPercent, Rounding rounding) {
            this(day, today, schedule, firstIn, lastOut, punchCount, zone, leave, remote, remoteRequiresPunch,
                    remoteMinSpanPercent, rounding, 0);
        }

        public Input(LocalDate day, LocalDate today, WorkSchedule schedule, Instant firstIn, Instant lastOut,
                     long punchCount, ZoneId zone, LeaveDay leave, LeavePart remote, boolean remoteRequiresPunch,
                     int remoteMinSpanPercent) {
            this(day, today, schedule, firstIn, lastOut, punchCount, zone, leave, remote, remoteRequiresPunch,
                    remoteMinSpanPercent, Rounding.DEFAULT);
        }

        public Input(LocalDate day, LocalDate today, WorkSchedule schedule, Instant firstIn, Instant lastOut,
                     long punchCount, ZoneId zone, LeaveDay leave) {
            this(day, today, schedule, firstIn, lastOut, punchCount, zone, leave, null, true, 0);
        }

        public Input(LocalDate day, LocalDate today, WorkSchedule schedule, Instant firstIn, Instant lastOut,
                     long punchCount, ZoneId zone) {
            this(day, today, schedule, firstIn, lastOut, punchCount, zone, null);
        }
    }

    // expectedStart / expectedEnd: khung giờ phải có mặt (null khi không phải làm: lễ, nghỉ tuần, nghỉ cả ngày).
    public record Result(TimesheetStatus status, int lateMinutes, int earlyMinutes, int workedMinutes,
                         BigDecimal paidUnits, LocalTime expectedStart, LocalTime expectedEnd) {
    }

    public static Result compute(Input in) {
        WorkSchedule schedule = in.schedule();
        int worked = in.punchCount() >= 2 ? workedMinutes(in) : 0;
        switch (schedule.dayType()) {
            case HOLIDAY -> {
                return new Result(TimesheetStatus.HOLIDAY, 0, 0, worked, BigDecimal.ZERO, null, null);
            }
            case WEEKLY_OFF -> {
                return new Result(TimesheetStatus.OFF, 0, 0, worked, BigDecimal.ZERO, null, null);
            }
            case WORKING_DAY -> {
                return workingDay(in, worked);
            }
        }
        throw new IllegalStateException("Unknown day type " + schedule.dayType());
    }

    private static Result workingDay(Input in, int worked) {
        LeaveDay leave = in.leave();
        if (leave != null && leave.fullDay()) {
            boolean paid = leave.paidUnits().signum() > 0;
            return new Result(paid ? TimesheetStatus.LEAVE_PAID : TimesheetStatus.LEAVE_UNPAID, 0, 0, worked,
                    leave.paidUnits(), null, null);
        }
        // Khung phải có mặt: cả ngày, hoặc buổi còn lại khi nghỉ nửa ngày.
        LocalTime start = leave != null && leave.morning() ? WorkSchedule.LUNCH_END : in.schedule().morningStart();
        LocalTime end = leave != null && leave.afternoon() ? WorkSchedule.LUNCH_START : in.schedule().afternoonEnd();
        // Phần công của buổi làm: WFH không áp tỷ lệ giờ (TS-63), ngày văn phòng áp tỷ lệ ở nhánh dưới (TS-59, 60).
        BigDecimal share = leave == null ? BigDecimal.ONE : HALF;
        BigDecimal leaveUnits = leave == null ? BigDecimal.ZERO : leave.paidUnits();

        boolean past = in.day().isBefore(in.today());
        boolean remote = in.remote() != null;
        if (remote && !in.remoteRequiresPunch() && !in.day().isAfter(in.today())) {
            return new Result(TimesheetStatus.REMOTE, 0, 0, worked, share.add(leaveUnits), start, end);
        }
        if (in.punchCount() == 0) {
            // ABSENT: 0 công (cộng phần nghỉ có lương); UPCOMING: chưa tính, null (TS-15).
            return new Result(past ? TimesheetStatus.ABSENT : TimesheetStatus.UPCOMING, 0, 0, 0,
                    past ? leaveUnits : null, start, end);
        }
        int late = minutesRoundedUp(in.day().atTime(start), local(in.firstIn(), in.zone()));
        if (in.punchCount() == 1) {
            // Thiếu giờ ra: công null (chờ HR quyết) cho tới khi quyết (TS-23, Q2; áp dụng cả ngày thường).
            return new Result(past ? TimesheetStatus.MISSING_OUT : TimesheetStatus.IN_PROGRESS, late, 0, 0, null,
                    start, end);
        }
        // Hai lần chấm quá gần nhau coi như thiếu giờ ra (WFH: TS-63; ngày văn phòng: TS-62). worked vẫn theo TS-21.
        if (!spansEnough(in, start, end, remote ? in.remoteMinSpanPercent() : in.officeMinSpanPercent())) {
            return new Result(past ? TimesheetStatus.MISSING_OUT : TimesheetStatus.IN_PROGRESS, late, 0, worked,
                    null, start, end);
        }
        int early = minutesRoundedUp(local(in.lastOut(), in.zone()), in.day().atTime(end));
        TimesheetStatus status = remote ? TimesheetStatus.REMOTE
                : late > 0 && early > 0 ? TimesheetStatus.LATE_EARLY
                : late > 0 ? TimesheetStatus.LATE
                : early > 0 ? TimesheetStatus.EARLY
                : TimesheetStatus.WORK;
        BigDecimal workUnits = remote ? share : PaidUnitsRule.workUnits(in, start, end, share);
        return new Result(status, late, early, worked, workUnits.add(leaveUnits), start, end);
    }

    // Hai lần chấm phải cách nhau ít nhất minSpanPercent của khung giờ phải làm.
    private static boolean spansEnough(Input in, LocalTime start, LocalTime end, int minSpanPercent) {
        long span = Duration.between(in.firstIn(), in.lastOut()).toSeconds();
        return span * 100 >= Duration.between(start, end).toSeconds() * minSpanPercent;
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
