package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.common.security.DataScope;
import com.hrmworkforce.backend.modules.audit.dto.AuditEvent;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.service.NotificationParams;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.OfficeClosingRow;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.OfficeStatus;
import com.hrmworkforce.backend.modules.timesheet.enums.PeriodStatus;
import com.hrmworkforce.backend.modules.timesheet.repository.TimesheetOfficeClosingRepository;
import com.hrmworkforce.backend.modules.timesheet.repository.TimesheetOfficeClosingRepository.EmployeeRange;
import com.hrmworkforce.backend.modules.timesheet.repository.TimesheetOfficeClosingRepository.OfficeData;
import com.hrmworkforce.backend.modules.user.dto.ActiveAccount;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.hrmworkforce.backend.modules.timesheet.service.TimesheetPeriodService.MANAGE_PERMISSION;
import static com.hrmworkforce.backend.modules.timesheet.service.TimesheetPeriodService.parseMonth;

@Service
@RequiredArgsConstructor
public class TimesheetOfficeClosingService {

    private final TimesheetOfficeClosingRepository closings;
    private final TimesheetPeriodGuard periodGuard;
    private final JdbcTemplate jdbc;
    private final TimesheetService timesheets;
    private final CurrentUserProvider currentUser;
    private final DataScopeService dataScope;
    private final OrgQueryService organization;
    private final EmployeeQueryService employees;
    private final AuditService audit;
    private final UserDirectoryService users;
    private final NotificationService notifications;
    private final Clock clock;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<OfficeClosingRow> list(String month) {
        UUID scope = scopedOffice(null);
        YearMonth ym = parseMonth(month);
        boolean open = !periodGuard.isLockedSnapshot(ym.atDay(1));
        return closings.offices(ym, scope, false).stream().map(row -> view(ym, row, open, scope == null)).toList();
    }

    @Transactional
    public OfficeClosingRow close(String month, UUID officeId) {
        UUID scope = scopedOffice(officeId);
        YearMonth ym = parseMonth(month);
        if (!ended(ym)) {
            throw new BusinessException(ErrorCode.PERIOD_NOT_ENDED);
        }
        lockOpenPeriod(ym);
        OfficeData office = office(ym, officeId);
        List<EmployeeRange> targets = closings.unfrozenEmployees(ym, officeId);
        if (targets.isEmpty()) {
            throw new BusinessException(office.closingId() == null
                    ? ErrorCode.RESOURCE_NOT_FOUND : ErrorCode.OFFICE_ALREADY_CLOSED);
        }
        recompute(targets, officeId);
        List<UUID> targetIds = targets.stream().map(EmployeeRange::employeeId).toList();
        if (closings.blockers(ym, targetIds).any()) {
            throw new BusinessException(ErrorCode.OFFICE_CLOSE_BLOCKED);
        }
        UUID actor = currentUser.userId();
        UUID closingId = office.closingId() == null ? closings.create(ym, officeId, actor) : office.closingId();
        closings.freeze(ym, closingId, targetIds);
        audit.record(auditEvent(AuditAction.TIMESHEET_OFFICE_CLOSED, closingId, ym, office)
                .meta("employees", targets.size()));
        if (closings.unclosedOffices(ym, null).isEmpty()) {
            notifications.notifyUsers(NotificationType.TIMESHEET_OFFICES_CLOSED,
                    users.activeAccountsWithRole("HR_COMPANY").stream().map(ActiveAccount::userId).toList(),
                    NotificationParams.of("month", month), link(month));
        }
        return view(ym, office(ym, officeId), true, scope == null);
    }

    @Transactional
    public OfficeClosingRow reopen(String month, UUID officeId, String rawReason) {
        if (scopedOffice(null) != null) {
            throw new BusinessException(ErrorCode.PERIOD_LOCK_SCOPE);
        }
        String reason = TimesheetChangeLogService.requiredReason(rawReason);
        YearMonth ym = parseMonth(month);
        lockOpenPeriod(ym);
        OfficeData office = office(ym, officeId);
        if (office.closingId() == null) {
            throw new BusinessException(ErrorCode.OFFICE_NOT_CLOSED);
        }
        List<EmployeeRange> unfrozen = closings.reopen(ym, office.closingId(), currentUser.userId(), reason);
        recompute(unfrozen, null);
        audit.record(auditEvent(AuditAction.TIMESHEET_OFFICE_REOPENED, office.closingId(), ym, office)
                .meta("reason", reason).meta("employees", unfrozen.size()));
        var officeEmployeeIds = employees.idsInOffice(officeId);
        notifications.notifyUsers(NotificationType.TIMESHEET_OFFICE_REOPENED,
                users.activeAccountsWithRole("HR").stream()
                        .filter(account -> account.employeeId() != null && officeEmployeeIds.contains(account.employeeId()))
                        .map(ActiveAccount::userId).toList(),
                NotificationParams.of("officeName", office.officeName(), "month", month, "reason", reason), link(month));
        return view(ym, office(ym, officeId), true, true);
    }

    private void lockOpenPeriod(YearMonth month) {
        LocalDate start = month.atDay(1);
        periodGuard.ensureRow(start);
        String status = jdbc.queryForObject("""
                select status from timesheet_periods where period_month = ? for update
                """, String.class, start);
        if (PeriodStatus.LOCKED.name().equals(status)) {
            throw new BusinessException(ErrorCode.PERIOD_LOCKED);
        }
    }

    private void recompute(List<EmployeeRange> targets, UUID closingOffice) {
        record Range(LocalDate from, LocalDate to) {}
        Map<UUID, EmployeeSummary> summaries = employees.findByIds(targets.stream().map(EmployeeRange::employeeId).toList())
                .stream().collect(Collectors.toMap(EmployeeSummary::id, Function.identity()));
        Map<Range, List<EmployeeSummary>> byRange = new LinkedHashMap<>();
        for (EmployeeRange target : targets) {
            EmployeeSummary employee = summaries.get(target.employeeId());
            if (employee != null && !target.from().isAfter(target.to())) {
                byRange.computeIfAbsent(new Range(target.from(), target.to()), ignored -> new ArrayList<>())
                        .add(officeSnapshot(employee, closingOffice));
            }
        }
        byRange.forEach((range, batch) -> timesheets.recomputeUnderPeriodLock(batch, range.from(), range.to()));
    }

    // Nếu hồ sơ vừa chuyển văn phòng, lần chốt vẫn dùng văn phòng đã đọc khi chọn danh sách.
    private static EmployeeSummary officeSnapshot(EmployeeSummary employee, UUID closingOffice) {
        if (closingOffice == null || closingOffice.equals(employee.officeId())) {
            return employee;
        }
        return new EmployeeSummary(employee.id(), employee.employeeCode(), employee.fullName(), employee.workEmail(),
                closingOffice, employee.departmentId(), employee.teamId(), employee.positionId(), employee.level(),
                employee.employmentType(), employee.status(), employee.hireDate(), employee.terminationDate());
    }

    private UUID scopedOffice(UUID requestedOffice) {
        if (!currentUser.require().hasPermission(MANAGE_PERMISSION)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        DataScope scope = dataScope.scopeOf(MANAGE_PERMISSION)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        if (scope == DataScope.ALL) {
            return null;
        }
        if (scope != DataScope.OFFICE) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        UUID ownOffice = currentUser.employeeId().flatMap(organization::officeOf)
                .orElseThrow(() -> new BusinessException(ErrorCode.FORBIDDEN));
        if (requestedOffice != null && !ownOffice.equals(requestedOffice)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
        return ownOffice;
    }

    private OfficeData office(YearMonth month, UUID officeId) {
        return closings.offices(month, officeId, true).stream().findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
    }

    private OfficeClosingRow view(YearMonth month, OfficeData row, boolean open, boolean company) {
        OfficeStatus status = row.closingId() == null ? OfficeStatus.OPEN
                : row.employees() == row.closedEmployees() ? OfficeStatus.CLOSED : OfficeStatus.PARTIAL;
        var blockers = row.blockers();
        return new OfficeClosingRow(row.officeId(), row.officeName(), status, row.employees(), row.closedEmployees(),
                blockers.missingOut(), blockers.pendingOvertime(), blockers.openDisputes(), row.notResponded(),
                row.closedAt(), row.closedByName(), row.reopenedAt(), row.reopenedByName(), row.reopenReason(),
                open && ended(month) && row.employees() > row.closedEmployees() && !blockers.any(),
                open && company && row.closingId() != null);
    }

    private boolean ended(YearMonth month) {
        return LocalDate.now(clock.withZone(WorkScheduleService.DEFAULT_ZONE)).isAfter(month.atEndOfMonth());
    }

    private static AuditEvent auditEvent(AuditAction action, UUID id, YearMonth month, OfficeData office) {
        return AuditEvent.of(action).target(AuditTargetType.TIMESHEET_OFFICE_CLOSING, id.toString(), office.officeName())
                .meta("officeId", office.officeId()).meta("month", month.toString());
    }

    private static String link(String month) {
        return "/timesheets/periods?month=" + month;
    }
}
