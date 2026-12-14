package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.common.security.DataScope;
import com.hrmworkforce.backend.modules.calendar.service.OfficeCalendarService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceIncidentDtos.CancelResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceIncidentDtos.CreateRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceIncidentDtos.CreateResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceIncidentDtos.IncidentView;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceIncidentDtos.Status;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.EmployeeTimesheet;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.TimesheetDayResponse;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog.Action;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetChangeLogService.Entry;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AttendanceIncidentService {

    private static final String MANAGE = MissingOutDecisionService.MANAGE_PERMISSION;
    private static final int LOCK_NAMESPACE = 0x4149;
    private static final Duration MAX_DURATION = Duration.ofDays(3);
    private static final String INCIDENTS = """
            select id, office_id, start_at, end_at, reason, status, created_by, created_at, cancel_reason
            from attendance_incidents where is_current and superseded_by is null
            """;

    private final JdbcTemplate jdbcTemplate;
    private final TimesheetService timesheetService;
    private final TimesheetPeriodGuard periodGuard;
    private final TimesheetChangeLogService changeLogService;
    private final EmployeeQueryService employeeQueryService;
    private final OrgQueryService orgQueryService;
    private final OfficeCalendarService officeCalendarService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final UserDirectoryService userDirectoryService;
    private final Clock clock;

    private record Incident(UUID id, UUID officeId, OffsetDateTime start, OffsetDateTime end, String reason,
                            Status status, UUID createdBy, OffsetDateTime createdAt, String cancelReason) {
    }

    private record DateRange(LocalDate first, LocalDate last) {
        static DateRange of(OffsetDateTime start, OffsetDateTime end, ZoneId zone) {
            return new DateRange(start.atZoneSameInstant(zone).toLocalDate(),
                    end.minusNanos(1).atZoneSameInstant(zone).toLocalDate());
        }
    }

    private record DayKey(UUID employeeId, LocalDate date) {
    }

    private record Counts(int employees, int days) {
    }

    @Transactional
    public CreateResponse create(CreateRequest request) {
        String reason = TimesheetChangeLogService.requiredReason(request.reason());
        UUID officeId = request.officeId();
        if (officeId == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Office is required");
        }
        scopedOffice(officeId);
        OffsetDateTime start = request.startAt();
        OffsetDateTime end = request.endAt();
        if (start == null || end == null || !end.isAfter(start) || end.toInstant().isAfter(clock.instant())) {
            throw new BusinessException(ErrorCode.INVALID_RANGE);
        }
        if (Duration.between(start, end).compareTo(MAX_DURATION) > 0) {
            throw new BusinessException(ErrorCode.INCIDENT_TOO_LONG);
        }
        DateRange dates = DateRange.of(start, end, zoneOf(officeId));
        lockOffice(officeId);
        periodGuard.assertOfficeOpen(officeId, dates.first(), dates.last());
        if (Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                select exists (select 1 from attendance_incidents
                    where office_id = ? and status = 'ACTIVE' and is_current and superseded_by is null
                      and start_at < ? and end_at > ?)
                """, Boolean.class, officeId, end, start))) {
            throw new BusinessException(ErrorCode.INCIDENT_OVERLAP);
        }

        List<EmployeeSummary> employees = employeesIn(officeId);
        List<EmployeeTimesheet> before = timesheetService.recomputeBatch(employees, dates.first(), dates.last());
        UUID actor = currentUserProvider.userId();
        UUID id = jdbcTemplate.queryForObject("""
                insert into attendance_incidents (office_id, start_at, end_at, reason, created_by, updated_by)
                values (?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, officeId, start, end, reason, actor, actor);
        List<EmployeeTimesheet> after = timesheetService.recomputeBatch(employees, dates.first(), dates.last());
        Counts counts = logChanges(officeId, id, actor, Action.INCIDENT_CREATE, reason, before, after);
        return new CreateResponse(id, counts.employees(), counts.days());
    }

    @Transactional
    public CancelResponse cancel(UUID id, String suppliedReason) {
        UUID allowedOffice = scopedOffice(null);
        String reason = TimesheetChangeLogService.requiredReason(suppliedReason);
        Incident incident = find(id);
        UUID officeId = incident.officeId();
        if (allowedOffice != null && !allowedOffice.equals(officeId)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        lockOffice(officeId);
        incident = find(id);
        if (incident.status() == Status.CANCELLED) {
            throw new BusinessException(ErrorCode.ALREADY_CANCELLED);
        }
        DateRange dates = DateRange.of(incident.start(), incident.end(), zoneOf(officeId));
        periodGuard.assertOfficeOpen(officeId, dates.first(), dates.last());

        List<EmployeeSummary> employees = employeesIn(officeId);
        List<EmployeeTimesheet> before = timesheetService.recomputeBatch(employees, dates.first(), dates.last());
        UUID actor = currentUserProvider.userId();
        jdbcTemplate.update("""
                update attendance_incidents set status = 'CANCELLED', cancel_reason = ?,
                    updated_at = now(), updated_by = ?, version = version + 1 where id = ?
                """, reason, actor, id);
        List<EmployeeTimesheet> after = timesheetService.recomputeBatch(employees, dates.first(), dates.last());
        Counts counts = logChanges(officeId, id, actor, Action.INCIDENT_CANCEL, reason, before, after);
        return new CancelResponse(id, Status.CANCELLED, counts.days());
    }

    @Transactional(readOnly = true)
    public List<IncidentView> list(YearMonth month, UUID officeId) {
        UUID filter = scopedOffice(officeId);
        ZoneId officeZone = filter == null ? null : zoneOf(filter);
        var start = month.atDay(1);
        var end = month.plusMonths(1).atDay(1);
        OffsetDateTime lower = officeZone == null ? start.minusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC)
                : start.atStartOfDay(officeZone).toOffsetDateTime();
        OffsetDateTime upper = officeZone == null ? end.plusDays(1).atStartOfDay().atOffset(ZoneOffset.UTC)
                : end.atStartOfDay(officeZone).toOffsetDateTime();
        List<Incident> rows = jdbcTemplate.query(INCIDENTS + """
                 and (?::uuid is null or office_id = ?) and start_at < ? and end_at > ?
                 order by start_at desc, id desc
                """, AttendanceIncidentService::read, filter, filter, upper, lower);
        if (officeZone == null) {
            Map<UUID, ZoneId> zones = new HashMap<>();
            rows = rows.stream().filter(incident -> {
                DateRange dates = DateRange.of(incident.start(), incident.end(),
                        zones.computeIfAbsent(incident.officeId(), this::zoneOf));
                return dates.first().isBefore(end) && !dates.last().isBefore(start);
            }).toList();
        }
        Map<UUID, OrgUnitRefResponse> offices = orgQueryService.officeRefs(rows.stream().map(Incident::officeId)
                .distinct().toList());
        Map<UUID, String> names = userDirectoryService.displayNames(rows.stream().map(Incident::createdBy)
                .filter(Objects::nonNull).distinct().toList());
        return rows.stream().map(incident -> {
            OrgUnitRefResponse office = offices.get(incident.officeId());
            return new IncidentView(incident.id(), incident.officeId(), office == null ? null : office.name(),
                    incident.start(), incident.end(), incident.reason(), incident.status(),
                    incident.createdBy() == null ? null : names.get(incident.createdBy()), incident.createdAt(),
                    incident.cancelReason());
        }).toList();
    }

    private UUID scopedOffice(UUID requestedOffice) {
        if (!currentUserProvider.require().hasPermission(MANAGE)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        DataScope scope = dataScopeService.scopeOf(MANAGE).orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        if (scope == DataScope.ALL) {
            return requestedOffice;
        }
        if (scope != DataScope.OFFICE) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        UUID ownOffice = currentUserProvider.employeeId().flatMap(orgQueryService::officeOf)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        if (requestedOffice != null && !ownOffice.equals(requestedOffice)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return ownOffice;
    }

    private ZoneId zoneOf(UUID officeId) {
        return officeCalendarService.zoneOf(officeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Office not found"));
    }

    private List<EmployeeSummary> employeesIn(UUID officeId) {
        return employeeQueryService.findByIds(employeeQueryService.idsInOffice(officeId)).stream()
                .filter(employee -> officeId.equals(employee.officeId())).toList();
    }

    // Khóa theo văn phòng để hai yêu cầu đồng thời không cùng ghi khung trùng nhau.
    private void lockOffice(UUID officeId) {
        jdbcTemplate.query("select pg_advisory_xact_lock(?, hashtext(?))", (RowCallbackHandler) rs -> {},
                LOCK_NAMESPACE, officeId.toString());
    }

    private Incident find(UUID id) {
        return jdbcTemplate.query(INCIDENTS + " and id = ?", AttendanceIncidentService::read, id).stream()
                .findFirst().orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    private static Incident read(ResultSet rs, int row) throws SQLException {
        return new Incident(rs.getObject("id", UUID.class), rs.getObject("office_id", UUID.class),
                rs.getObject("start_at", OffsetDateTime.class), rs.getObject("end_at", OffsetDateTime.class),
                rs.getString("reason"), Status.valueOf(rs.getString("status")), rs.getObject("created_by", UUID.class),
                rs.getObject("created_at", OffsetDateTime.class), rs.getString("cancel_reason"));
    }

    private Counts logChanges(UUID officeId, UUID id, UUID actor, Action action, String reason,
                              List<EmployeeTimesheet> before, List<EmployeeTimesheet> after) {
        Map<DayKey, TimesheetDayResponse> original = new HashMap<>();
        before.forEach(employee -> employee.days().forEach(day ->
                original.put(new DayKey(employee.employee().id(), day.workDate()), day)));
        List<Entry> entries = new ArrayList<>();
        Set<UUID> affected = new HashSet<>();
        for (EmployeeTimesheet employee : after) {
            UUID employeeId = employee.employee().id();
            for (TimesheetDayResponse day : employee.days()) {
                TimesheetDayResponse previous = original.get(new DayKey(employeeId, day.workDate()));
                if (!day.equals(previous)) {
                    affected.add(employeeId);
                    entries.add(new Entry(employeeId, day.workDate(), officeId, action, actor,
                            TimesheetChangeLogService.snapshot(previous), TimesheetChangeLogService.snapshot(day),
                            previous.source(), day.source(), reason, "ATTENDANCE_INCIDENT", id));
                }
            }
        }
        changeLogService.appendBatch(entries);
        return new Counts(affected.size(), entries.size());
    }
}
