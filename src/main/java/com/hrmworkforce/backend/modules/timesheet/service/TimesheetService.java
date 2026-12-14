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
import com.hrmworkforce.backend.modules.timesheet.enums.PaidUnitsSource;
import com.hrmworkforce.backend.modules.timesheet.service.PaidUnitsRule.Rounding;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetDayResolver.DayOverride;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetDayResolver.Resolved;
import com.hrmworkforce.backend.modules.timesheet.service.WorkScheduleService.AppliedSchedule;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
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
 Nguồn công của ngày (quét / giải trình / quyết định HR / sửa công / sự cố) do TimesheetDayResolver chọn từ dữ liệu
 DayOverrideSource nạp; khóa advisory theo nhân viên giữ mọi lần tính lại của một người nối tiếp nhau.
 Khóa kỳ (2.6, TimesheetPeriodGuard chế độ mềm): ngày thuộc kỳ đã LOCKED không bao giờ bị upsert và đường đọc trả
 dòng đã lưu thay vì tính lại (TS-11, TS-50); hành động người dùng (chế độ nghiêm) đã bị chặn ở nơi gọi.
 */
@Service
@RequiredArgsConstructor
public class TimesheetService {

    static final String READ_PERMISSION = PermissionCodes.ATTENDANCE_READ;
    static final int MAX_RANGE_DAYS = 62;
    static final int MAX_TEAM_RANGE_DAYS = 31;
    static final int MAX_TEAM_SIZE = 200;
    // Hằng thứ nhất của khóa advisory hai số nguyên (số thứ hai là hashtext của id nhân viên): 'TS' = 0x5453.
    static final int LOCK_NAMESPACE = 0x5453;
    static final String REMOTE_REQUIRES_PUNCH = "attendance.remote_requires_punch";
    static final String REMOTE_MIN_SPAN_PERCENT = "attendance.remote_min_span_percent";
    static final String ROUNDING_MODE = "attendance.paid_units_rounding_mode";
    static final String ROUNDING_STEP = "attendance.paid_units_rounding_step";
    static final String OFFICE_MIN_SPAN_PERCENT = "attendance.min_span_percent";
    // Mặc định khi chưa có khóa / giá trị hiệu lực (TS-59, TS-62).
    static final int DEFAULT_OFFICE_MIN_SPAN_PERCENT = 50;

    private static final String UPSERT = """
            insert into timesheet_days (employee_id, work_date, office_id, day_type, status, scheduled_start, scheduled_end,
                                        first_in, last_out, late_minutes, early_minutes, worked_minutes, paid_units,
                                        leave_part, leave_type_code, remote_part, outside_office, computed_at,
                                        paid_units_source, decision_id, incident_id, needs_review, current_adjustment_id)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            on conflict on constraint uk_timesheet_days_employee_day do update
            set office_id = excluded.office_id, day_type = excluded.day_type, status = excluded.status,
                scheduled_start = excluded.scheduled_start, scheduled_end = excluded.scheduled_end,
                first_in = excluded.first_in, last_out = excluded.last_out, late_minutes = excluded.late_minutes,
                early_minutes = excluded.early_minutes, worked_minutes = excluded.worked_minutes,
                paid_units = excluded.paid_units, leave_part = excluded.leave_part,
                leave_type_code = excluded.leave_type_code, remote_part = excluded.remote_part,
                outside_office = excluded.outside_office, computed_at = excluded.computed_at,
                paid_units_source = excluded.paid_units_source, decision_id = excluded.decision_id,
                incident_id = excluded.incident_id, needs_review = excluded.needs_review,
                current_adjustment_id = excluded.current_adjustment_id, updated_at = now(),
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
    private final DayOverrideSource dayOverrideSource;
    private final TimesheetPeriodGuard periodGuard;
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

    /*
     Tính lại các ngày đã tới trong [from, to] của một người (sau khi đơn nghỉ được duyệt / hủy, có lần chấm, hoặc
     sau khi ghi giải trình / quyết định / sự cố / sửa công). Giữ khóa chia sẻ của kỳ trước khóa advisory nhân viên. Chỉ ghi timesheet_days, không ghi bảng quyết định, giải trình, sự cố, sửa
     công, vết. Bên gọi phải dùng chung giao dịch (REQUIRED), không REQUIRES_NEW (sẽ tự khóa chết).
     Đường hệ thống (chế độ mềm): ngày đã chốt văn phòng hoặc thuộc kỳ LOCKED bị bỏ qua, không ném lỗi.
     */
    @Transactional
    public void recompute(UUID employeeId, LocalDate from, LocalDate to) {
        employeeQueryService.findById(employeeId).ifPresent(employee -> {
            LocalDate today = workScheduleService.today(employee);
            LocalDate last = to.isAfter(today) ? today : to;
            if (!from.isAfter(last) && !allLocked(from, last)
                    && !allFrozen(employeeId, from, last)) {
                lockEmployee(employeeId);
                refresh(List.of(employee), from, last, true);
            }
        });
    }

    /*
     Tính lại một lô nhân viên cho cùng một khoảng (chốt kỳ, bước 4): lấy khóa advisory của cả lô theo id tăng dần
     (chờ tới khi lấy được) rồi tính một lần cho cả lô. Chỉ ghi timesheet_days. Phải gọi trong giao dịch.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public List<EmployeeTimesheet> recomputeBatch(List<EmployeeSummary> employees, LocalDate from, LocalDate to) {
        if (!employees.isEmpty() && !allLocked(from, to)) {
            Object[] ids = employees.stream().map(EmployeeSummary::id).distinct().sorted().toArray();
            jdbcTemplate.query(con -> {
                var statement = con.prepareStatement("""
                        select pg_advisory_xact_lock(?, hashtext(e.id::text))
                        from unnest(?::uuid[]) with ordinality as e(id, position)
                        order by e.position
                        """);
                statement.setInt(1, LOCK_NAMESPACE);
                statement.setArray(2, con.createArrayOf("uuid", ids));
                return statement;
            }, (RowCallbackHandler) rs -> {});
            return refresh(employees, from, to, true);
        }
        return List.of();
    }

    // Khóa FOR UPDATE của kỳ đã loại mọi đường ghi khác trong tháng.
    void recomputeUnderPeriodLock(List<EmployeeSummary> employees, LocalDate from, LocalDate to) {
        if (!employees.isEmpty()) {
            refresh(employees, from, to, true);
        }
    }

    private boolean allFrozen(UUID employeeId, LocalDate from, LocalDate to) {
        Set<LocalDate> frozen = periodGuard.frozenMonths(List.of(employeeId), from, to)
                .getOrDefault(employeeId, Set.of());
        return java.time.temporal.ChronoUnit.MONTHS.between(YearMonth.from(from), YearMonth.from(to)) + 1
                == frozen.size();
    }

    private boolean allLocked(LocalDate from, LocalDate to) {
        Set<LocalDate> locked = periodGuard.lockedMonths(from, to);
        for (LocalDate m = TimesheetPeriodGuard.monthStart(from); !m.isAfter(to); m = m.plusMonths(1)) {
            if (!locked.contains(m)) {
                return false;
            }
        }
        return true;
    }

    // Khóa theo nhân viên, chờ tới khi lấy được; tự nhả khi giao dịch kết thúc, cùng giao dịch lấy lại được.
    @Transactional(propagation = Propagation.MANDATORY)
    public void lockEmployee(UUID employeeId) {
        jdbcTemplate.query("select pg_advisory_xact_lock(?, hashtext(?))", (RowCallbackHandler) rs -> {
        }, LOCK_NAMESPACE, employeeId.toString());
    }

    // Đường đọc (of, team) không được chờ: bận thì vẫn tính để hiển thị nhưng bỏ upsert của người đó.
    private boolean tryLockEmployee(UUID employeeId) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("select pg_try_advisory_xact_lock(?, hashtext(?))",
                Boolean.class, LOCK_NAMESPACE, employeeId.toString()));
    }

    private static final String STORED_DAYS = """
            select employee_id, work_date, day_type, status, scheduled_start, scheduled_end, first_in, last_out,
                   late_minutes, early_minutes, worked_minutes, paid_units, leave_part, leave_type_code, remote_part,
                   outside_office, current_adjustment_id, paid_units_source, needs_review
            from timesheet_days where employee_id = any(?) and work_date between ? and ?
            """;

    // Dòng đã lưu của các ngày thuộc kỳ LOCKED (đường đọc không tính lại kỳ đã khóa).
    private Map<UUID, Map<LocalDate, TimesheetDayResponse>> storedLockedDays(List<UUID> ids, LocalDate from,
                                                                            LocalDate to, Set<LocalDate> locked,
                                                                         Map<UUID, Set<LocalDate>> frozen) {
        Map<UUID, Map<LocalDate, TimesheetDayResponse>> stored = new java.util.HashMap<>();
        jdbcTemplate.query(con -> {
            java.sql.PreparedStatement ps = con.prepareStatement(STORED_DAYS);
            ps.setArray(1, con.createArrayOf("uuid", ids.toArray()));
            ps.setObject(2, from);
            ps.setObject(3, to);
            return ps;
        }, (RowCallbackHandler) rs -> {
            LocalDate day = rs.getObject("work_date", LocalDate.class);
            UUID employeeId = rs.getObject("employee_id", UUID.class);
            LocalDate month = TimesheetPeriodGuard.monthStart(day);
            if (!locked.contains(month) && !frozen.getOrDefault(employeeId, Set.of()).contains(month)) {
                return;
            }
            java.sql.Time start = rs.getTime("scheduled_start");
            java.sql.Time end = rs.getTime("scheduled_end");
            String leavePart = rs.getString("leave_part");
            String remotePart = rs.getString("remote_part");
            stored.computeIfAbsent(employeeId, k -> new java.util.HashMap<>()).put(day,
                    new TimesheetDayResponse(day, com.hrmworkforce.backend.modules.calendar.enums.DayType
                            .valueOf(rs.getString("day_type")),
                            com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus
                                    .valueOf(rs.getString("status")),
                            null, start == null ? null : start.toLocalTime(), end == null ? null : end.toLocalTime(),
                            instant(rs.getObject("first_in", java.time.OffsetDateTime.class)),
                            instant(rs.getObject("last_out", java.time.OffsetDateTime.class)),
                            rs.getInt("late_minutes"), rs.getInt("early_minutes"), rs.getInt("worked_minutes"),
                            rs.getBigDecimal("paid_units"), leavePart == null ? null : LeavePart.valueOf(leavePart),
                            rs.getString("leave_type_code"),
                            remotePart == null ? null : LeavePart.valueOf(remotePart),
                            rs.getBoolean("outside_office"), rs.getObject("current_adjustment_id", UUID.class),
                            PaidUnitsSource.valueOf(rs.getString("paid_units_source")), rs.getBoolean("needs_review")));
        });
        return stored;
    }

    private static Instant instant(java.time.OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }

    private List<EmployeeTimesheet> refresh(List<EmployeeSummary> employees, LocalDate from, LocalDate to) {
        return refresh(employees, from, to, false);
    }

    private List<EmployeeTimesheet> refresh(List<EmployeeSummary> employees, LocalDate from, LocalDate to,
                                            boolean employeesLocked) {
        Set<LocalDate> locked = periodGuard.lockedMonths(from, to);
        List<UUID> ids = employees.stream().map(EmployeeSummary::id).toList();
        Map<UUID, Set<LocalDate>> frozen = periodGuard.frozenMonths(ids, from, to);
        Map<UUID, Map<LocalDate, TimesheetDayResponse>> stored = locked.isEmpty() && frozen.isEmpty() ? Map.of()
                : storedLockedDays(ids, from, to, locked, frozen);
        // Khóa trước khi đọc lần chấm, đơn và bảng quyết định.
        Set<UUID> writable = new HashSet<>();
        employees.stream().map(EmployeeSummary::id).sorted().forEach(id -> {
            if (employeesLocked || tryLockEmployee(id)) {
                writable.add(id);
            }
        });
        Map<UUID, Map<LocalDate, AppliedSchedule>> schedules = workScheduleService.schedulesOf(employees, from, to);
        Map<UUID, Map<LocalDate, DailyPunches>> punches = attendancePunchService
                .dailyPunches(ids, from, to).stream()
                .collect(Collectors.groupingBy(DailyPunches::employeeId,
                        Collectors.toMap(DailyPunches::workDate, Function.identity())));
        Map<UUID, Map<LocalDate, LeaveDay>> leaves = leaveQueryService.approvedLeaveDays(ids, from, to);
        Map<UUID, Map<LocalDate, LeavePart>> remotes = leaveQueryService.approvedRemoteDays(ids, from, to);
        Map<UUID, ZoneId> zones = new HashMap<>();
        employees.forEach(employee -> zones.computeIfAbsent(employee.officeId(), id -> workScheduleService.zoneOf(employee)));
        Map<UUID, Map<LocalDate, Map<PaidUnitsSource, DayOverride>>> overrides = dayOverrideSource
                .load(employees, schedules, leaves, from, to, zones);
        Map<UUID, Map<LocalDate, UUID>> adjustmentIds = dayOverrideSource.currentAdjustmentIds(ids.toArray(), from, to);
        record OfficeDay(UUID officeId, LocalDate day) {}
        record DayPolicies(Rounding rounding, int minSpan) {}
        record RemotePolicies(boolean requiresPunch, int minSpan) {}
        Map<OfficeDay, DayPolicies> dayPolicies = new HashMap<>();
        Map<OfficeDay, RemotePolicies> remotePolicies = new HashMap<>();
        Instant now = clock.instant();
        List<Object[]> rows = new ArrayList<>();
        List<EmployeeTimesheet> result = new ArrayList<>();
        for (EmployeeSummary employee : employees) {
            ZoneId zone = zones.get(employee.officeId());
            LocalDate today = LocalDate.ofInstant(now, zone);
            Map<LocalDate, DailyPunches> mine = punches.getOrDefault(employee.id(), Map.of());
            Map<LocalDate, LeaveDay> myLeaves = leaves.getOrDefault(employee.id(), Map.of());
            Map<LocalDate, LeavePart> myRemotes = remotes.getOrDefault(employee.id(), Map.of());
            Map<LocalDate, Map<PaidUnitsSource, DayOverride>> myOverrides = overrides.getOrDefault(employee.id(),
                    Map.of());
            boolean canWrite = writable.contains(employee.id());
            Set<LocalDate> frozenForEmployee = frozen.getOrDefault(employee.id(), Set.of());
            Map<LocalDate, TimesheetDayResponse> savedDays = stored.getOrDefault(employee.id(), Map.of());
            List<TimesheetDayResponse> days = new ArrayList<>();
            schedules.get(employee.id()).forEach((day, applied) -> {
                LocalDate month = TimesheetPeriodGuard.monthStart(day);
                if (frozenForEmployee.contains(month) && !locked.contains(month)) {
                    TimesheetDayResponse saved = savedDays.get(day);
                    if (saved != null) {
                        days.add(saved);
                    }
                    return;
                }
                DailyPunches p = mine.get(day);
                LeavePart remote = myRemotes.get(day);
                // Chỉ đọc tham số khi ngày đó có WFH: bảng công đội có nhiều người × nhiều ngày.
                OfficeDay key = new OfficeDay(employee.officeId(), day);
                RemotePolicies remotePolicy = remote == null ? new RemotePolicies(true, 0)
                        : remotePolicies.computeIfAbsent(key, ignored -> new RemotePolicies(
                                policySettings.getBoolean(REMOTE_REQUIRES_PUNCH, employee.officeId(), day),
                                policySettings.getInt(REMOTE_MIN_SPAN_PERCENT, employee.officeId(), day)));
                DayPolicies policy = dayPolicies.computeIfAbsent(key, ignored ->
                        new DayPolicies(roundingOf(employee.officeId(), day), officeMinSpanOf(employee.officeId(), day)));
                ComputedDay computed = computeDay(day, today, applied, p, myLeaves.get(day), remote,
                        remotePolicy.requiresPunch(), remotePolicy.minSpan(), zone, myOverrides.getOrDefault(day, Map.of()),
                        policy.rounding(), policy.minSpan());
                if (locked.contains(month)) {
                    // Kỳ đã khóa: trả dòng đã lưu (nếu có), không upsert (TS-11).
                    TimesheetDayResponse saved = savedDays.get(day);
                    TimesheetDayResponse r = computed.response();
                    days.add(saved == null ? r : new TimesheetDayResponse(saved.workDate(), saved.dayType(),
                            saved.status(), r.scheduleSource(), saved.scheduledStart(), saved.scheduledEnd(),
                            saved.firstIn(), saved.lastOut(), saved.lateMinutes(), saved.earlyMinutes(),
                            saved.workedMinutes(), saved.paidUnits(), saved.leavePart(), saved.leaveTypeCode(),
                            saved.remotePart(), saved.outsideOffice(), saved.currentAdjustmentId(), saved.source(),
                            saved.needsReview()));
                    return;
                }
                UUID adjustmentId = adjustmentIds.getOrDefault(employee.id(), Map.of()).get(day);
                TimesheetDayResponse r = computed.response();
                days.add(new TimesheetDayResponse(r.workDate(), r.dayType(), r.status(), r.scheduleSource(),
                        r.scheduledStart(), r.scheduledEnd(), r.firstIn(), r.lastOut(), r.lateMinutes(), r.earlyMinutes(),
                        r.workedMinutes(), r.paidUnits(), r.leavePart(), r.leaveTypeCode(), r.remotePart(),
                        r.outsideOffice(), adjustmentId, r.source(), r.needsReview()));
                if (canWrite && !day.isAfter(today)) {
                    rows.add(upsertRow(employee, computed, adjustmentId, now));
                }
            });
            result.add(new EmployeeTimesheet(EmployeeRef.of(employee), days, TimesheetSummarizer.summarize(days)));
        }
        if (!rows.isEmpty()) {
            jdbcTemplate.batchUpdate(UPSERT, rows);
        }
        return result;
    }

    /*
     Làm tròn công theo tỷ lệ giờ (TS-59): chế độ và bước đọc từ policy_settings theo văn phòng và ngày. Chưa có khóa
     hoặc giá trị không đọc được thì dùng mặc định (HALF_UP, bước 0,1).
     */
    private Rounding roundingOf(UUID officeId, LocalDate day) {
        RoundingMode mode = policySettings.findRaw(ROUNDING_MODE, officeId, day)
                .flatMap(TimesheetService::parseMode).orElse(Rounding.DEFAULT.mode());
        BigDecimal step = policySettings.findRaw(ROUNDING_STEP, officeId, day)
                .flatMap(TimesheetService::parseStep).orElse(Rounding.DEFAULT.step());
        return new Rounding(mode, step);
    }

    // Khoảng cách tối thiểu giữa vào và ra (TS-62), phần trăm khung giờ phải làm.
    private int officeMinSpanOf(UUID officeId, LocalDate day) {
        return policySettings.findRaw(OFFICE_MIN_SPAN_PERCENT, officeId, day)
                .flatMap(TimesheetService::parseInt).orElse(DEFAULT_OFFICE_MIN_SPAN_PERCENT);
    }

    private static Optional<RoundingMode> parseMode(String raw) {
        return switch (raw.trim().toUpperCase()) {
            case "HALF_UP" -> Optional.of(RoundingMode.HALF_UP);
            case "DOWN" -> Optional.of(RoundingMode.DOWN);
            case "UP" -> Optional.of(RoundingMode.UP);
            default -> Optional.empty();
        };
    }

    private static Optional<BigDecimal> parseStep(String raw) {
        try {
            BigDecimal step = new BigDecimal(raw.trim());
            return step.signum() > 0 ? Optional.of(step) : Optional.empty();
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private static Optional<Integer> parseInt(String raw) {
        try {
            int value = Integer.parseInt(raw.trim());
            return value >= 0 && value <= 100 ? Optional.of(value) : Optional.empty();
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    // Kết quả một ngày: dòng trả ra API và nguồn quyết định công (cho các cột nguồn của timesheet_days).
    record ComputedDay(TimesheetDayResponse response, Resolved resolved) {
    }

    static ComputedDay computeDay(LocalDate day, LocalDate today, AppliedSchedule applied, DailyPunches p,
                                  LeaveDay leave, LeavePart remote, boolean remoteRequiresPunch,
                                  int remoteMinSpanPercent, ZoneId zone, Map<PaidUnitsSource, DayOverride> overrides,
                                  Rounding rounding, int officeMinSpanPercent) {
        WorkSchedule schedule = applied.schedule();
        Instant first = p == null ? null : p.firstIn();
        Instant last = p == null ? null : p.lastOut();
        long count = p == null ? 0 : p.count();
        // Đơn nghỉ chỉ có nghĩa vào ngày làm việc (ngày lễ / nghỉ tuần nằm trong khoảng đơn không tính là nghỉ phép).
        LeaveDay applies = schedule.isWorkingDay() ? leave : null;
        // WFH chỉ có nghĩa vào ngày làm việc không nghỉ cả ngày (ngày lễ có thể được nhập sau khi đơn đã duyệt).
        LeavePart remoteApplies = schedule.isWorkingDay() && (applies == null || !applies.fullDay()) ? remote : null;
        boolean outsideOffice = p != null && p.personalCount() > 0 && remoteApplies == null;
        TimesheetCalculator.Input input = new TimesheetCalculator.Input(day, today, schedule, first, last, count, zone,
                applies, remoteApplies, remoteRequiresPunch, remoteMinSpanPercent, rounding, officeMinSpanPercent);
        // Chọn nguồn công (TS-12, Q9): quét hoặc giải trình / quyết định HR / sửa công / sự cố.
        Resolved resolved = TimesheetDayResolver.resolve(input, TimesheetCalculator.compute(input), overrides);
        TimesheetCalculator.Result r = resolved.result();
        DayOverride adjustment = overrides.get(PaidUnitsSource.HR_ADJUST);
        boolean manualTimes = resolved.source() == PaidUnitsSource.HR_ADJUST && adjustment.in() != null;
        LocalTime start = r.expectedStart() != null ? r.expectedStart() : schedule.morningStart();
        LocalTime end = r.expectedEnd() != null ? r.expectedEnd() : schedule.afternoonEnd();
        TimesheetDayResponse response = new TimesheetDayResponse(day, schedule.dayType(), r.status(),
                applied.source(), start, end, manualTimes ? adjustment.in() : first,
                resolved.source() == PaidUnitsSource.HR_ADJUST && adjustment.out() != null ? adjustment.out()
                        : count >= 2 ? last : null, r.lateMinutes(), r.earlyMinutes(),
                r.workedMinutes(), r.paidUnits(), applies == null ? null : applies.part(),
                applies == null ? null : applies.leaveTypeCode(), remoteApplies, outsideOffice, null, resolved.source(),
                resolved.needsReview());
        return new ComputedDay(response, resolved);
    }

    private static Object[] upsertRow(EmployeeSummary employee, ComputedDay computed, UUID adjustmentId, Instant now) {
        TimesheetDayResponse d = computed.response();
        Resolved r = computed.resolved();
        return new Object[]{employee.id(), d.workDate(), employee.officeId(), d.dayType().name(), d.status().name(),
                d.scheduledStart(), d.scheduledEnd(), timestamp(d.firstIn()), timestamp(d.lastOut()), d.lateMinutes(),
                d.earlyMinutes(), d.workedMinutes(), d.paidUnits(), d.leavePart() == null ? null : d.leavePart().name(),
                d.leaveTypeCode(), d.remotePart() == null ? null : d.remotePart().name(), d.outsideOffice(),
                Timestamp.from(now), r.source().name(), r.decisionId(), r.incidentId(), r.needsReview(), adjustmentId};
    }

    private static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    private static void checkRange(LocalDate from, LocalDate to, int maxDays) {
        if (to.isBefore(from) || from.plusDays(maxDays).isBefore(to)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Date range must be valid and at most %d days".formatted(maxDays));
        }
    }
}
