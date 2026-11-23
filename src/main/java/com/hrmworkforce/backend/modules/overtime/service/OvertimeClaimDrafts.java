package com.hrmworkforce.backend.modules.overtime.service;

import com.hrmworkforce.backend.modules.attendance.service.AttendancePunchService;
import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.overtime.calc.OvertimePairing;
import com.hrmworkforce.backend.modules.overtime.calc.OvertimePairing.Interval;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.ClaimDraft;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.DraftTask;
import com.hrmworkforce.backend.modules.overtime.service.OvertimeRules.Window;
import com.hrmworkforce.backend.modules.project.service.TaskQueryService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/*
 Hạn khai và gợi ý khung giờ khai từ lần chấm (ot-kpi.md mục 1.1, 1.9 claim-draft).
  - Hạn khai: ngày làm việc thứ overtime.claim_window_working_days sau ngày làm thêm, theo lịch áp dụng của người đó.
  - Gợi ý: ghép cặp lần chấm của ngày đó (cộng lần chấm hôm sau trước giờ kết thúc muộn nhất + độ trễ); ngày làm việc
    chỉ lấy phần sau giờ kết thúc riêng. Bắt đầu làm tròn lên, kết thúc làm tròn xuống theo bước làm tròn. Lần chấm lẻ
    hoặc không còn khoảng nào thì không gợi ý.
 */
@Component
@RequiredArgsConstructor
public class OvertimeClaimDrafts {

    private static final int LOOKAHEAD_DAYS = 31;

    private final TimesheetQueryService timesheetQueryService;
    private final AttendancePunchService punchService;
    private final TaskQueryService taskQueryService;
    private final OvertimePolicy policy;

    public LocalDate deadline(EmployeeSummary employee, LocalDate workDate) {
        int needed = policy.on(workDate).claimWindowWorkingDays();
        if (needed <= 0) {
            return workDate;
        }
        int count = 0;
        Map<LocalDate, WorkSchedule> schedules = timesheetQueryService.schedulesOf(employee, workDate.plusDays(1),
                workDate.plusDays(LOOKAHEAD_DAYS));
        for (Map.Entry<LocalDate, WorkSchedule> e : schedules.entrySet()) {
            if (e.getValue().isWorkingDay() && ++count == needed) {
                return e.getKey();
            }
        }
        return workDate.plusDays(LOOKAHEAD_DAYS);
    }

    public Optional<Window> suggestedWindow(EmployeeSummary employee, LocalDate day) {
        return suggest(employee, day, timesheetQueryService.scheduleOn(employee, day), punches(employee, day));
    }

    public ClaimDraft draft(EmployeeSummary employee, LocalDate day, LocalDate today) {
        WorkSchedule schedule = timesheetQueryService.scheduleOn(employee, day);
        ZoneId zone = timesheetQueryService.zoneOf(employee);
        List<Instant> punches = punches(employee, day);
        Optional<Window> window = suggest(employee, day, schedule, punches);
        LocalDate deadline = deadline(employee, day);
        List<DraftTask> tasks = taskQueryService.overtimeTasksOf(employee.id(), day).stream()
                .map(t -> new DraftTask(t.taskId(), t.key(), t.title(), t.projectId(), t.projectName())).toList();
        int minutes = window.map(w -> (int) Duration.between(w.start(), w.end()).toMinutes()).orElse(0);
        return new ClaimDraft(day, window.map(w -> w.start().atZone(zone).toLocalTime()).orElse(null),
                window.map(w -> w.end().atZone(zone).toLocalTime()).orElse(null), !today.isAfter(deadline), deadline,
                tasks, schedule.dayType(), schedule.isWorkingDay() ? schedule.afternoonEnd() : null, punches, minutes);
    }

    private List<Instant> punches(EmployeeSummary employee, LocalDate day) {
        OvertimePolicy.Values values = policy.on(day);
        ZoneId zone = timesheetQueryService.zoneOf(employee);
        Instant until = day.plusDays(1).atTime(values.latestEndNextDay()).atZone(zone).toInstant()
                .plus(Duration.ofMinutes(values.punchGraceMinutes()));
        List<Instant> result = new ArrayList<>(punchService.punchesOf(employee.id(), day));
        punchService.punchesOf(employee.id(), day.plusDays(1)).stream().filter(p -> p.isBefore(until))
                .forEach(result::add);
        return result.stream().distinct().sorted().toList();
    }

    private Optional<Window> suggest(EmployeeSummary employee, LocalDate day, WorkSchedule schedule,
                                     List<Instant> punches) {
        if (punches.isEmpty() || punches.size() % 2 != 0) {
            return Optional.empty();
        }
        OvertimePolicy.Values values = policy.on(day);
        ZoneId zone = timesheetQueryService.zoneOf(employee);
        Instant lower = schedule.isWorkingDay() ? day.atTime(schedule.afternoonEnd()).atZone(zone).toInstant()
                : day.atStartOfDay(zone).toInstant();
        Instant upper = day.plusDays(1).atTime(values.latestEndNextDay()).atZone(zone).toInstant();
        List<Interval> kept = OvertimePairing.presence(punches).stream()
                .filter(i -> i.to().isAfter(lower) && i.from().isBefore(upper)).toList();
        if (kept.isEmpty()) {
            return Optional.empty();
        }
        Instant first = kept.getFirst().from().isBefore(lower) ? lower : kept.getFirst().from();
        Instant last = kept.getLast().to().isAfter(upper) ? upper : kept.getLast().to();
        int step = Math.max(1, values.roundingMinutes());
        Instant start = round(first, zone, step, true);
        Instant end = round(last, zone, step, false);
        return end.isAfter(start) ? Optional.of(new Window(start, end)) : Optional.empty();
    }

    // Làm tròn theo bước phút trong ngày của múi giờ văn phòng (up = lên, không thì xuống).
    static Instant round(Instant instant, ZoneId zone, int step, boolean up) {
        ZonedDateTime time = instant.atZone(zone);
        ZonedDateTime floor = time.truncatedTo(ChronoUnit.MINUTES);
        int minuteOfDay = floor.getHour() * 60 + floor.getMinute();
        int down = minuteOfDay / step * step;
        ZonedDateTime rounded = floor.truncatedTo(ChronoUnit.DAYS).plusMinutes(down);
        if (up && rounded.isBefore(time)) {
            rounded = rounded.plusMinutes(step);
        }
        return rounded.toInstant();
    }
}
