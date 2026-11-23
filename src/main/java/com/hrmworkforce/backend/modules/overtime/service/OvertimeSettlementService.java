package com.hrmworkforce.backend.modules.overtime.service;

import com.hrmworkforce.backend.modules.attendance.service.AttendancePunchService;
import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.calendar.enums.DayType;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.overtime.calc.OvertimePairing;
import com.hrmworkforce.backend.modules.overtime.entity.OvertimeRequest;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeStatus;
import com.hrmworkforce.backend.modules.overtime.enums.PunchIssue;
import com.hrmworkforce.backend.modules.overtime.event.OvertimeChangedEvent;
import com.hrmworkforce.backend.modules.overtime.repository.OvertimeRequestRepository;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/*
 Tính giờ làm thêm thật của phiếu đang hiệu lực từ lần chấm (ot-kpi.md mục 1.3) và chuyển trạng thái theo thời gian:
  - ACTIVE: chỉ tính khi khung đã bắt đầu; qua end_at mà lần chấm đủ cặp (hoặc không có lần chấm nào) thì SETTLED;
    số lần chấm lẻ thì giữ ACTIVE, 0 phút, punch_issue = ODD_PUNCHES chờ HR;
  - SETTLED: tính lại khi lần chấm hoặc lịch đổi, chừng nào kỳ công của tháng đó chưa khóa;
 Lần chấm dùng: lần chấm có ngày công work_date, cộng lần chấm của ngày sau trước end_at + độ trễ (phiếu qua nửa đêm).
 Giờ làm thường trong lịch (giờ riêng của người đó) bị trừ ra. Đổi gì thì phát OvertimeChangedEvent.
 */
@Service
@RequiredArgsConstructor
public class OvertimeSettlementService {

    private final OvertimeRequestRepository repository;
    private final AttendancePunchService punchService;
    private final EmployeeQueryService employeeQueryService;
    private final TimesheetQueryService timesheetQueryService;
    private final OvertimePolicy policy;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    // Tính lại các phiếu hiệu lực có thể dùng lần chấm của ngày công day (phiếu của day và của hôm trước).
    @Transactional
    public int recomputeDay(UUID employeeId, LocalDate day) {
        int changed = 0;
        for (OvertimeRequest r : repository.findInRange(List.of(employeeId), day.minusDays(1), day,
                OvertimeStatus.COUNTED)) {
            if (recompute(r)) {
                changed++;
            }
        }
        return changed;
    }

    @Transactional
    public boolean recompute(UUID overtimeId) {
        return repository.findById(overtimeId).map(this::recompute).orElse(false);
    }

    // Phiếu vừa hiệu lực: chuyển lần chấm sau nửa đêm về ngày làm thêm rồi tính.
    @Transactional
    public void activate(UUID overtimeId) {
        OvertimeRequest r = repository.findById(overtimeId).orElse(null);
        if (r == null || r.getStatus() != OvertimeStatus.ACTIVE) {
            return;
        }
        EmployeeSummary employee = employeeQueryService.findById(r.getEmployeeId()).orElse(null);
        if (employee == null) {
            return;
        }
        ZoneId zone = timesheetQueryService.zoneOf(employee);
        Instant nextDay = r.getWorkDate().plusDays(1).atStartOfDay(zone).toInstant();
        Instant until = r.getEndAt().plus(grace(r));
        if (until.isAfter(nextDay)) {
            punchService.moveToDay(r.getEmployeeId(), nextDay, until, r.getWorkDate());
        }
        recompute(r);
    }

    boolean recompute(OvertimeRequest r) {
        if (!OvertimeStatus.COUNTED.contains(r.getStatus())) {
            return false;
        }
        if (r.getStatus() == OvertimeStatus.SETTLED && timesheetQueryService.isLocked(r.getWorkDate())) {
            return false;
        }
        Instant now = clock.instant();
        if (now.isBefore(r.getStartAt())) {
            return false;
        }
        EmployeeSummary employee = employeeQueryService.findById(r.getEmployeeId()).orElse(null);
        if (employee == null) {
            return false;
        }
        OvertimePolicy.Values values = policy.on(r.getWorkDate());
        ZoneId zone = timesheetQueryService.zoneOf(employee);
        WorkSchedule schedule = timesheetQueryService.scheduleOn(employee, r.getWorkDate());
        LocalDate day = r.getWorkDate();
        Instant workStart = schedule.isWorkingDay() ? day.atTime(schedule.morningStart()).atZone(zone).toInstant()
                : null;
        Instant workEnd = schedule.isWorkingDay() ? day.atTime(schedule.afternoonEnd()).atZone(zone).toInstant()
                : null;
        OvertimePairing.Result result = OvertimePairing.compute(new OvertimePairing.Input(punchesFor(r), r.getStartAt(),
                r.getEndAt(), workStart, workEnd, day, zone, values.nightStart(), values.nightEnd(),
                values.roundingMinutes()));

        OvertimeStatus status = r.getStatus();
        boolean complete = result.issue() != PunchIssue.ODD_PUNCHES;
        if (status == OvertimeStatus.ACTIVE && complete && !now.isBefore(r.getEndAt())) {
            status = OvertimeStatus.SETTLED;
        }
        DayType dayType = schedule.dayType();
        boolean changed = status != r.getStatus() || r.getPaidMinutesNormal() != result.normalMinutes()
                || r.getPaidMinutesNight() != result.nightMinutes() || r.getDayType() != dayType
                || !Objects.equals(r.getPunchIssue(), result.issue());
        if (!changed) {
            return false;
        }
        if (status == OvertimeStatus.SETTLED && r.getStatus() != OvertimeStatus.SETTLED) {
            r.setSettledAt(now);
        }
        r.setStatus(status);
        r.setPaidMinutesNormal(result.normalMinutes());
        r.setPaidMinutesNight(result.nightMinutes());
        r.setDayType(dayType);
        r.setPunchIssue(result.issue());
        publish(r);
        return true;
    }

    // Lần chấm của ngày làm thêm, cộng lần chấm ngày sau trước end_at + độ trễ (còn mang ngày công của hôm sau).
    List<Instant> punchesFor(OvertimeRequest r) {
        List<Instant> punches = new ArrayList<>(punchService.punchesOf(r.getEmployeeId(), r.getWorkDate()));
        Instant until = r.getEndAt().plus(grace(r));
        punchService.punchesOf(r.getEmployeeId(), r.getWorkDate().plusDays(1)).stream()
                .filter(p -> p.isBefore(until)).forEach(punches::add);
        return punches.stream().distinct().sorted().toList();
    }

    private Duration grace(OvertimeRequest r) {
        return Duration.ofMinutes(policy.punchGraceMinutes(r.getWorkDate()));
    }

    private void publish(OvertimeRequest r) {
        eventPublisher.publishEvent(new OvertimeChangedEvent(r.getId(), r.getEmployeeId(), r.getWorkDate(),
                r.getStatus()));
    }
}
