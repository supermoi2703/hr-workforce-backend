package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.attendance.dto.DailyPunches;
import com.hrmworkforce.backend.modules.attendance.service.AttendancePunchService;
import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.leave.service.LeaveQueryService;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.EmployeeRef;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.EmployeeTimesheet;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.TimesheetDayResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.TimesheetSummary;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;
import com.hrmworkforce.backend.modules.timesheet.service.WorkScheduleService.AppliedSchedule;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/*
 Bảng công theo ngày (việc 2.3). Mỗi lần đọc thì tính lại từ lịch áp dụng + đơn nghỉ / WFH đã duyệt + lần chấm rồi upsert
 timesheet_days cho các ngày đã tới (ngày tương lai chỉ trả về để vẽ lịch). Có lần chấm mới thì TimesheetPunchListener
 tính lại ngày đó; đơn nghỉ / WFH được duyệt hoặc hủy thì TimesheetLeaveListener tính lại các ngày của đơn.
 Chưa có khóa kỳ (2.6): khi có thì bỏ qua các ngày của kỳ đã khóa.
 */
@Service
@RequiredArgsConstructor
public class TimesheetService {

    static final String READ_PERMISSION = PermissionCodes.ATTENDANCE_READ;
    static final int MAX_RANGE_DAYS = 62;
    static final int MAX_TEAM_RANGE_DAYS = 31;
    static final int MAX_TEAM_SIZE = 200;
    static final String REMOTE_REQUIRES_PUNCH = "attendance.remote_requires_punch";
    static final String REMOTE_MIN_SPAN_PERCENT = "attendance.remote_min_span_percent";
    private static final BigDecimal HALF = new BigDecimal("0.5");

    private static final String UPSERT = """
            insert into timesheet_days (employee_id, work_date, office_id, day_type, status, scheduled_start, scheduled_end,
                                        first_in, last_out, late_minutes, early_minutes, worked_minutes, paid_units,
                                        leave_part, leave_type_code, remote_part, outside_office, computed_at)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            on conflict on constraint uk_timesheet_days_employee_day do update
            set office_id = excluded.office_id, day_type = excluded.day_type, status = excluded.status,
                scheduled_start = excluded.scheduled_start, scheduled_end = excluded.scheduled_end,
                first_in = excluded.first_in, last_out = excluded.last_out, late_minutes = excluded.late_minutes,
                early_minutes = excluded.early_minutes, worked_minutes = excluded.worked_minutes,
                paid_units = excluded.paid_units, leave_part = excluded.leave_part,
                leave_type_code = excluded.leave_type_code, remote_part = excluded.remote_part,
                outside_office = excluded.outside_office, computed_at = excluded.computed_at, updated_at = now(),
                version = timesheet_days.version + 1
            """;

    private final WorkScheduleService workScheduleService;
    private final AttendancePunchService attendancePunchService;
    private final LeaveQueryService leaveQueryService;
    private final PolicySettings policySettings;
    private final EmployeeQueryService employeeQueryService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    // Bảng công của một người (mặc định là người đang đăng nhập), trong phạm vi dữ liệu.
    @Transactional
    public EmployeeTimesheet of(UUID employeeId, LocalDate from, LocalDate to) {
        checkRange(from, to, MAX_RANGE_DAYS);
        UUID id = employeeId != null ? employeeId : currentUserProvider.requireEmployeeId();
        dataScopeService.requireAccess(READ_PERMISSION, id);
        EmployeeSummary employee = employeeQueryService.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Employee not found"));
        return refresh(List.of(employee), from, to).getFirst();
    }

    /*
     Bảng công của những người trong phạm vi (lịch đội). Phạm vi toàn công ty (HR) thì phải chọn văn phòng.
     */
    @Transactional
    public List<EmployeeTimesheet> team(LocalDate from, LocalDate to, UUID officeId) {
        checkRange(from, to, MAX_TEAM_RANGE_DAYS);
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(READ_PERMISSION);
        Set<UUID> ids;
        if (visible.isPresent()) {
            ids = visible.get();
        } else if (officeId != null) {
            ids = employeeQueryService.idsInOffice(officeId);
        } else {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "officeId is required for company-wide scope");
        }
        if (ids.size() > MAX_TEAM_SIZE) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Too many employees (%d), choose a smaller scope".formatted(ids.size()));
        }
        List<EmployeeSummary> employees = employeeQueryService.findByIds(ids).stream()
                .filter(e -> officeId == null || officeId.equals(e.officeId()))
                .sorted(Comparator.comparing(EmployeeSummary::fullName, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
        return employees.isEmpty() ? List.of() : refresh(employees, from, to);
    }

    // Tính lại một ngày của một người (sau khi có lần chấm mới).
    @Transactional
    public void recompute(UUID employeeId, LocalDate day) {
        recompute(employeeId, day, day);
    }

    // Tính lại các ngày đã tới trong [from, to] của một người (sau khi đơn nghỉ được duyệt / hủy).
    @Transactional
    public void recompute(UUID employeeId, LocalDate from, LocalDate to) {
        employeeQueryService.findById(employeeId).ifPresent(employee -> {
            LocalDate today = workScheduleService.today(employee);
            LocalDate last = to.isAfter(today) ? today : to;
            if (!from.isAfter(last)) {
                refresh(List.of(employee), from, last);
            }
        });
    }

    private List<EmployeeTimesheet> refresh(List<EmployeeSummary> employees, LocalDate from, LocalDate to) {
        Map<UUID, Map<LocalDate, AppliedSchedule>> schedules = workScheduleService.schedulesOf(employees, from, to);
        List<UUID> ids = employees.stream().map(EmployeeSummary::id).toList();
        Map<UUID, Map<LocalDate, DailyPunches>> punches = attendancePunchService
                .dailyPunches(ids, from, to).stream()
                .collect(Collectors.groupingBy(DailyPunches::employeeId,
                        Collectors.toMap(DailyPunches::workDate, Function.identity())));
        Map<UUID, Map<LocalDate, LeaveDay>> leaves = leaveQueryService.approvedLeaveDays(ids, from, to);
        Map<UUID, Map<LocalDate, LeavePart>> remotes = leaveQueryService.approvedRemoteDays(ids, from, to);
        Instant now = clock.instant();
        List<Object[]> rows = new ArrayList<>();
        List<EmployeeTimesheet> result = new ArrayList<>();
        for (EmployeeSummary employee : employees) {
            ZoneId zone = workScheduleService.zoneOf(employee);
            LocalDate today = LocalDate.ofInstant(now, zone);
            Map<LocalDate, DailyPunches> mine = punches.getOrDefault(employee.id(), Map.of());
            Map<LocalDate, LeaveDay> myLeaves = leaves.getOrDefault(employee.id(), Map.of());
            Map<LocalDate, LeavePart> myRemotes = remotes.getOrDefault(employee.id(), Map.of());
            List<TimesheetDayResponse> days = new ArrayList<>();
            schedules.get(employee.id()).forEach((day, applied) -> {
                DailyPunches p = mine.get(day);
                LeavePart remote = myRemotes.get(day);
                // Chỉ đọc tham số khi ngày đó có WFH: bảng công đội có nhiều người × nhiều ngày.
                boolean requiresPunch = remote == null
                        || policySettings.getBoolean(REMOTE_REQUIRES_PUNCH, employee.officeId(), day);
                int minSpan = remote == null ? 0
                        : policySettings.getInt(REMOTE_MIN_SPAN_PERCENT, employee.officeId(), day);
                TimesheetDayResponse response = computeDay(day, today, applied, p, myLeaves.get(day), remote,
                        requiresPunch, minSpan, zone);
                days.add(response);
                if (!day.isAfter(today)) {
                    rows.add(upsertRow(employee, response, now));
                }
            });
            result.add(new EmployeeTimesheet(EmployeeRef.of(employee), days, summarize(days)));
        }
        if (!rows.isEmpty()) {
            jdbcTemplate.batchUpdate(UPSERT, rows);
        }
        return result;
    }

    static TimesheetDayResponse computeDay(LocalDate day, LocalDate today, AppliedSchedule applied, DailyPunches p,
                                           LeaveDay leave, LeavePart remote, boolean remoteRequiresPunch,
                                           int remoteMinSpanPercent, ZoneId zone) {
        WorkSchedule schedule = applied.schedule();
        Instant first = p == null ? null : p.firstIn();
        Instant last = p == null ? null : p.lastOut();
        long count = p == null ? 0 : p.count();
        // Đơn nghỉ chỉ có nghĩa vào ngày làm việc (ngày lễ / nghỉ tuần nằm trong khoảng đơn không tính là nghỉ phép).
        LeaveDay applies = schedule.isWorkingDay() ? leave : null;
        // WFH chỉ có nghĩa vào ngày làm việc không nghỉ cả ngày (ngày lễ có thể được nhập sau khi đơn đã duyệt).
        LeavePart remoteApplies = schedule.isWorkingDay() && (applies == null || !applies.fullDay()) ? remote : null;
        boolean outsideOffice = p != null && p.personalCount() > 0 && remoteApplies == null;
        TimesheetCalculator.Result r = TimesheetCalculator.compute(new TimesheetCalculator.Input(day, today, schedule,
                first, last, count, zone, applies, remoteApplies, remoteRequiresPunch, remoteMinSpanPercent));
        LocalTime start = r.expectedStart() != null ? r.expectedStart() : schedule.morningStart();
        LocalTime end = r.expectedEnd() != null ? r.expectedEnd() : schedule.afternoonEnd();
        return new TimesheetDayResponse(day, schedule.dayType(), r.status(), applied.source(), start, end, first,
                count >= 2 ? last : null, r.lateMinutes(), r.earlyMinutes(), r.workedMinutes(), r.paidUnits(),
                applies == null ? null : applies.part(), applies == null ? null : applies.leaveTypeCode(),
                remoteApplies, outsideOffice);
    }

    private static Object[] upsertRow(EmployeeSummary employee, TimesheetDayResponse d, Instant now) {
        return new Object[]{employee.id(), d.workDate(), employee.officeId(), d.dayType().name(), d.status().name(),
                d.scheduledStart(), d.scheduledEnd(), timestamp(d.firstIn()), timestamp(d.lastOut()), d.lateMinutes(),
                d.earlyMinutes(), d.workedMinutes(), d.paidUnits(), d.leavePart() == null ? null : d.leavePart().name(),
                d.leaveTypeCode(), d.remotePart() == null ? null : d.remotePart().name(), d.outsideOffice(),
                Timestamp.from(now)};
    }

    private static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    static TimesheetSummary summarize(List<TimesheetDayResponse> days) {
        BigDecimal paid = BigDecimal.ZERO;
        BigDecimal leaveDays = BigDecimal.ZERO;
        BigDecimal remoteDays = BigDecimal.ZERO;
        int lateCount = 0, lateMinutes = 0, earlyCount = 0, earlyMinutes = 0, absent = 0, missingOut = 0, outside = 0;
        for (TimesheetDayResponse d : days) {
            paid = paid.add(d.paidUnits());
            if (d.leavePart() != null) {
                leaveDays = leaveDays.add(d.leavePart() == LeavePart.FULL_DAY ? BigDecimal.ONE : HALF);
            }
            if (d.lateMinutes() > 0) {
                lateCount++;
                lateMinutes += d.lateMinutes();
            }
            if (d.earlyMinutes() > 0) {
                earlyCount++;
                earlyMinutes += d.earlyMinutes();
            }
            if (d.status() == TimesheetStatus.ABSENT) {
                absent++;
            }
            if (d.status() == TimesheetStatus.MISSING_OUT) {
                missingOut++;
            }
            if (d.status() == TimesheetStatus.REMOTE) {
                remoteDays = remoteDays.add(d.remotePart() == LeavePart.FULL_DAY ? BigDecimal.ONE : HALF);
            }
            if (d.outsideOffice()) {
                outside++;
            }
        }
        return new TimesheetSummary(paid, lateCount, lateMinutes, earlyCount, earlyMinutes, absent, missingOut,
                leaveDays, remoteDays, outside);
    }

    private static void checkRange(LocalDate from, LocalDate to, int maxDays) {
        if (to.isBefore(from) || from.plusDays(maxDays).isBefore(to)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Date range must be valid and at most %d days".formatted(maxDays));
        }
    }
}
