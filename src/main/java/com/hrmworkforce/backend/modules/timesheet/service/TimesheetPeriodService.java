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
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.Blocker;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.LockCheckResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.LockResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.LockSummary;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.OfficeRef;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.PeriodRow;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.PeriodStatusResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.Warnings;
import com.hrmworkforce.backend.modules.timesheet.enums.PeriodStatus;
import com.hrmworkforce.backend.modules.timesheet.exception.LockBlockedException;
import com.hrmworkforce.backend.modules.timesheet.repository.TimesheetOfficeClosingRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.sql.PreparedStatement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/*
 Chốt kỳ giữ luồng claim, tính lại theo lô và bù thay đổi giữa các lô. Ngày đã đóng băng giữ nguyên.
 Giao dịch cuối giữ FOR UPDATE dòng kỳ, kiểm mục chặn và các văn phòng còn thiếu rồi ghi LOCKED và audit.
 Chỉ phạm vi toàn công ty được chốt kỳ, gọi lại trả alreadyLocked.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TimesheetPeriodService {

    static final String MANAGE_PERMISSION = "attendance:manage";
    static final String BATCH_SIZE = "attendance.period_lock_batch_size";
    static final String CLAIM_TIMEOUT_MINUTES = "attendance.period_lock_claim_timeout_minutes";
    private static final Pattern MONTH = Pattern.compile("\\d{4}-(0[1-9]|1[0-2])");

    private final JdbcTemplate jdbcTemplate;
    private final PlatformTransactionManager transactionManager;
    private final TimesheetService timesheetService;
    private final TimesheetPeriodGuard periodGuard;
    private final EmployeeQueryService employeeQueryService;
    private final OrgQueryService organization;
    private final TimesheetOfficeClosingRepository officeClosings;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final AuditService auditService;
    private final PolicySettings policySettings;
    private final JsonMapper jsonMapper;
    private final Clock clock;

    // ===== đọc =====

    // 12 tháng của một năm (tạo lười dòng thiếu). HR thấy mọi kỳ; số ngày chặn cắt theo phạm vi dữ liệu.
    @Transactional
    public List<PeriodRow> list(int year) {
        requirePermission();
        if (year < 2000 || year > 2200) {
            throw new BusinessException(ErrorCode.INVALID_PERIOD, "Year is out of range");
        }
        for (int m = 1; m <= 12; m++) {
            ensureRow(YearMonth.of(year, m));
        }
        LocalDate from = LocalDate.of(year, 1, 1);
        LocalDate to = LocalDate.of(year, 12, 31);
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(MANAGE_PERMISSION);
        Map<LocalDate, Long> blockers = new HashMap<>();
        if (visible.isEmpty() || !visible.get().isEmpty()) {
            StringBuilder sql = new StringBuilder("""
                    select date_trunc('month', work_date)::date as m, count(*) as n from timesheet_days
                    where status = 'MISSING_OUT' and paid_units is null and work_date between ? and ?
                    """);
            List<Object> args = new ArrayList<>(List.of(from, to));
            visible.ifPresent(ids -> {
                sql.append(" and employee_id = any(?)");
                args.add(ids.toArray());
            });
            sql.append(" group by 1");
            query(sql.toString(), (rs, i) -> blockers.put(rs.getObject("m", LocalDate.class), rs.getLong("n")),
                    args.toArray());
            // Phiếu làm thêm còn chờ nhân viên / người duyệt cũng chặn chốt.
            StringBuilder ot = new StringBuilder("""
                    select date_trunc('month', work_date)::date as m, count(*) as n from overtime_requests
                    where status in ('WAIT_EMPLOYEE', 'WAIT_APPROVAL') and work_date between ? and ?
                    """);
            visible.ifPresent(ids -> ot.append(" and employee_id = any(?)"));
            ot.append(" group by 1");
            query(ot.toString(), (rs, i) -> blockers.merge(rs.getObject("m", LocalDate.class), rs.getLong("n"),
                    Long::sum), args.toArray());
        }
        boolean company = companyScope();
        LocalDate today = today();
        return jdbcTemplate.query("""
                select p.period_month, p.start_date, p.end_date, p.status, p.locked_at,
                       coalesce(e.full_name, u.email) as locked_by_name,
                       exists (
                           select 1 from employees emp
                           where emp.hire_date <= p.end_date
                             and (emp.termination_date is null or emp.termination_date >= p.start_date)
                             and not exists (
                                 select 1 from timesheet_office_closing_employees f
                                 where f.period_month = p.period_month and f.employee_id = emp.id
                             )
                       ) as has_unclosed_offices
                from timesheet_periods p
                left join users u on u.id = p.locked_by
                left join employees e on e.id = u.employee_id
                where p.period_month between ? and ? order by p.period_month
                """, (rs, i) -> {
            LocalDate month = rs.getObject("period_month", LocalDate.class);
            PeriodStatus status = PeriodStatus.valueOf(rs.getString("status"));
            LocalDate end = rs.getObject("end_date", LocalDate.class);
            long count = blockers.getOrDefault(month, 0L);
            OffsetDateTime lockedAt = rs.getObject("locked_at", OffsetDateTime.class);
            return new PeriodRow(month.toString().substring(0, 7), status,
                    rs.getObject("start_date", LocalDate.class), end, lockedAt == null ? null : lockedAt.toInstant(),
                    rs.getString("locked_by_name"),
                    status == PeriodStatus.OPEN && company && today.isAfter(end) && count == 0
                            && !rs.getBoolean("has_unclosed_offices"), count);
        }, from, to);
    }

    // Trạng thái kỳ cho mọi nhân viên: không có người chốt, không có số liệu. Chỉ đọc, không tạo dòng.
    @Transactional(readOnly = true)
    public PeriodStatusResponse status(String month) {
        YearMonth ym = parseMonth(month);
        List<PeriodStatusResponse> rows = jdbcTemplate.query(
                "select status, locked_at from timesheet_periods where period_month = ?", (rs, i) -> {
                    OffsetDateTime lockedAt = rs.getObject("locked_at", OffsetDateTime.class);
                    return new PeriodStatusResponse(ym.toString(), PeriodStatus.valueOf(rs.getString("status")),
                            lockedAt == null ? null : lockedAt.toInstant());
                }, ym.atDay(1));
        return rows.isEmpty() ? new PeriodStatusResponse(ym.toString(), PeriodStatus.OPEN, null) : rows.getFirst();
    }

    /*
     Kiểm trước khi chốt. Chỉ đọc các dòng đã lưu: không tính lại, không ghi (kể cả dòng kỳ và claim). Ngày chưa từng
     được tính thì chưa thấy ở đây; chốt tính lại cả tháng rồi mới kiểm (CK-04). HR văn phòng chỉ thấy phần của mình.
     */
    @Transactional(readOnly = true)
    public LockCheckResponse lockCheck(String month) {
        requirePermission();
        YearMonth ym = parseMonth(month);
        LocalDate start = ym.atDay(1);
        LocalDate end = ym.atEndOfMonth();
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(MANAGE_PERMISSION);
        PeriodStatus status = statusOf(start);
        Scoped scoped = new Scoped(visible.orElse(null));
        long total = scoped.empty() ? 0 : blockerTotal(start, end, scoped);
        List<Blocker> blockers = scoped.empty() ? List.of() : blockers(start, end, scoped);
        boolean company = companyScope();
        List<OfficeRef> unclosed = List.of();
        if (status == PeriodStatus.OPEN) {
            if (company) {
                unclosed = officeClosings.unclosedOffices(ym, null);
            } else if (dataScopeService.scopeOf(MANAGE_PERMISSION).orElse(null) == DataScope.OFFICE) {
                unclosed = currentUserProvider.employeeId().flatMap(organization::officeOf)
                        .map(office -> officeClosings.unclosedOffices(ym, office)).orElseGet(List::of);
            }
        }
        boolean canLock = status == PeriodStatus.OPEN && company && today().isAfter(end) && total == 0
                && unclosed.isEmpty();
        return new LockCheckResponse(ym.toString(), status, canLock, company ? "COMPANY" : "OFFICE", blockers, total,
                warnings(start, end, scoped), unclosed);
    }

    // ===== chốt =====

    public LockResponse lock(String month) {
        requirePermission();
        if (!companyScope()) {
            throw new BusinessException(ErrorCode.PERIOD_LOCK_SCOPE);
        }
        YearMonth ym = parseMonth(month);
        LocalDate start = ym.atDay(1);
        LocalDate end = ym.atEndOfMonth();
        if (!today().isAfter(end)) {
            throw new BusinessException(ErrorCode.PERIOD_NOT_ENDED);
        }
        UUID actor = currentUserProvider.userId();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);

        // 2. claim
        int timeout = policySettings.getInt(CLAIM_TIMEOUT_MINUTES);
        Claim claim = tx.execute(status -> {
            ensureRow(ym);
            int claimed = jdbcTemplate.update("""
                    update timesheet_periods set closing_started_at = now(), closing_started_by = ?, updated_at = now(),
                        version = version + 1
                    where period_month = ? and status = 'OPEN'
                      and (closing_started_at is null or closing_started_at < now() - make_interval(mins => ?))
                    """, actor, start, timeout);
            if (claimed == 1) {
                return new Claim(true, null);
            }
            return new Claim(false, statusOf(start) == PeriodStatus.LOCKED ? lockedResponse(start, ym) : null);
        });
        if (claim == null || !claim.claimed()) {
            if (claim != null && claim.already() != null) {
                return claim.already();
            }
            throw new BusinessException(ErrorCode.PERIOD_LOCK_IN_PROGRESS);
        }
        Instant claimedAt = jdbcTemplate.queryForObject(
                "select closing_started_at from timesheet_periods where period_month = ?", OffsetDateTime.class, start)
                .toInstant();

        try {
            // 3 + 4. tính lại cả tháng theo lô, mỗi lô một giao dịch
            long[] totals = recomputeMonth(tx, start, end);
            // 5. delta
            recomputeChanged(tx, start, end, claimedAt);
            // 6. giao dịch chốt
            Finished done = tx.execute(status -> finish(ym, start, end, actor, totals));
            if (done == null) {
                throw new IllegalStateException("Lock transaction returned nothing");
            }
            if (done.blocked() != null) {
                release(tx, start, actor);
                throw done.blocked();
            }
            return done.response();
        } catch (RuntimeException e) {
            release(tx, start, actor);
            throw e;
        }
    }

    private record Claim(boolean claimed, LockResponse already) {
    }

    // Kết quả bước 6: đã chốt (hoặc đã có người chốt xong) hoặc bị chặn (ném ra ngoài giao dịch, không rollback vô ích).
    private record Finished(LockResponse response, LockBlockedException blocked) {
    }

    // Bước 4: trả {số ngày, số ngày đổi so với trước khi tính lại}.
    private long[] recomputeMonth(TransactionTemplate tx, LocalDate start, LocalDate end) {
        List<EmployeeRange> all = jdbcTemplate.query("""
                select id, hire_date, termination_date from employees
                where hire_date <= ? and (termination_date is null or termination_date >= ?) order by id
                """, (rs, i) -> {
            LocalDate hire = rs.getObject("hire_date", LocalDate.class);
            LocalDate termination = rs.getObject("termination_date", LocalDate.class);
            return new EmployeeRange(rs.getObject("id", UUID.class), hire.isAfter(start) ? hire : start,
                    termination != null && termination.isBefore(end) ? termination : end);
        }, end, start);
        int size = Math.max(1, policySettings.getInt(BATCH_SIZE));
        long days = 0;
        long changed = 0;
        for (int i = 0; i < all.size(); i += size) {
            List<EmployeeRange> batch = all.subList(i, Math.min(all.size(), i + size));
            long[] result;
            try {
                result = tx.execute(status -> recomputeBatch(batch));
            } catch (RuntimeException e) {
                UUID culprit = findCulprit(tx, batch);
                log.warn("Closing recompute failed for employee {}", culprit, e);
                throw new BusinessException(ErrorCode.LOCK_RECOMPUTE_FAILED,
                        "Could not recompute the timesheet of employee %s".formatted(culprit));
            }
            days += result[0];
            changed += result[1];
        }
        // Số nhân viên nằm ở tổng; lưu ở totals[2].
        return new long[]{days, changed, all.size()};
    }

    private long[] recomputeBatch(List<EmployeeRange> batch) {
        Map<String, String> before = snapshot(batch);
        Map<List<LocalDate>, List<UUID>> byRange = new LinkedHashMap<>();
        for (EmployeeRange r : batch) {
            byRange.computeIfAbsent(List.of(r.from(), r.to()), k -> new ArrayList<>()).add(r.id());
        }
        Map<UUID, EmployeeSummary> summaries = new HashMap<>();
        employeeQueryService.findByIds(batch.stream().map(EmployeeRange::id).toList())
                .forEach(s -> summaries.put(s.id(), s));
        byRange.forEach((range, ids) -> timesheetService.recomputeBatch(
                ids.stream().map(summaries::get).filter(java.util.Objects::nonNull).toList(), range.get(0),
                range.get(1)));
        Map<String, String> after = snapshot(batch);
        long changed = after.entrySet().stream().filter(e -> !e.getValue().equals(before.get(e.getKey()))).count();
        return new long[]{after.size(), changed};
    }

    // key employee|date -> status|paid_units của các dòng trong khoảng tính của lô.
    private Map<String, String> snapshot(List<EmployeeRange> batch) {
        LocalDate from = batch.stream().map(EmployeeRange::from).min(LocalDate::compareTo).orElseThrow();
        LocalDate to = batch.stream().map(EmployeeRange::to).max(LocalDate::compareTo).orElseThrow();
        Map<String, String> rows = new HashMap<>();
        query("""
                select employee_id, work_date, status, paid_units from timesheet_days
                where employee_id = any(?) and work_date between ? and ?
                """, (rs, i) -> rows.put(rs.getString("employee_id") + "|" + rs.getString("work_date"),
                rs.getString("status") + "|" + rs.getBigDecimal("paid_units")),
                batch.stream().map(EmployeeRange::id).toArray(), from, to);
        return rows;
    }

    // Lô lỗi: thử lại từng người trong giao dịch riêng để biết người nào làm hỏng (chỉ khi đã lỗi).
    private UUID findCulprit(TransactionTemplate tx, List<EmployeeRange> batch) {
        for (EmployeeRange r : batch) {
            try {
                tx.execute(status -> recomputeBatch(List.of(r)));
            } catch (RuntimeException e) {
                return r.id();
            }
        }
        return null;
    }

    private void recomputeChanged(TransactionTemplate tx, LocalDate start, LocalDate end, Instant claimedAt) {
        List<UUID> changed = jdbcTemplate.queryForList("""
                select distinct employee_id from timesheet_change_log
                where work_date between ? and ? and created_at > ?
                """, UUID.class, start, end, java.sql.Timestamp.from(claimedAt));
        for (UUID id : changed) {
            try {
                tx.execute(status -> {
                    EmployeeSummary s = employeeQueryService.findById(id).orElse(null);
                    if (s != null) {
                        LocalDate from = s.hireDate() != null && s.hireDate().isAfter(start) ? s.hireDate() : start;
                        LocalDate to = s.terminationDate() != null && s.terminationDate().isBefore(end)
                                ? s.terminationDate() : end;
                        if (!from.isAfter(to)) {
                            timesheetService.recomputeBatch(List.of(s), from, to);
                        }
                    }
                    return null;
                });
            } catch (RuntimeException e) {
                throw new BusinessException(ErrorCode.LOCK_RECOMPUTE_FAILED,
                        "Could not recompute the timesheet of employee %s".formatted(id));
            }
        }
    }

    // Bước 6 (một giao dịch). Bị chặn thì ném LockBlockedException (giao dịch này chưa ghi gì nên rollback vô hại).
    private Finished finish(YearMonth ym, LocalDate start, LocalDate end, UUID actor, long[] totals) {
        List<Map<String, Object>> row = jdbcTemplate.queryForList("""
                select status, closing_started_by from timesheet_periods where period_month = ? for update
                """, start);
        if (row.isEmpty()) {
            throw new IllegalStateException("Period row missing for " + ym);
        }
        if ("LOCKED".equals(row.getFirst().get("status"))) {
            return new Finished(lockedResponse(start, ym), null);
        }
        if (!actor.equals(row.getFirst().get("closing_started_by"))) {
            throw new BusinessException(ErrorCode.PERIOD_LOCK_IN_PROGRESS);
        }
        Scoped all = new Scoped(null);
        long missingOut = missingOutTotal(start, end, all);
        long pendingOvertime = pendingOvertimeTotal(start, end, all);
        if (missingOut + pendingOvertime > 0) {
            return new Finished(null, new LockBlockedException(blockers(start, end, all), missingOut + pendingOvertime,
                    missingOut > 0 ? ErrorCode.LOCK_BLOCKED_MISSING_OUT : ErrorCode.LOCK_BLOCKED_PENDING_OVERTIME));
        }
        if (!officeClosings.unclosedOffices(ym, null).isEmpty()) {
            throw new BusinessException(ErrorCode.OFFICES_NOT_CLOSED);
        }
        Warnings warnings = warnings(start, end, all);
        LockSummary summary = new LockSummary(totals[2], totals[0], totals[1], warnings);
        Instant lockedAt = jdbcTemplate.queryForObject("""
                update timesheet_periods set status = 'LOCKED', locked_at = now(), locked_by = ?,
                    lock_summary = ?::jsonb, closing_started_at = null, closing_started_by = null, updated_at = now(),
                    version = version + 1
                where period_month = ? returning locked_at
                """, OffsetDateTime.class, actor, jsonMapper.writeValueAsString(summary), start).toInstant();
        periodGuard.forget(start);
        auditService.record(AuditEvent.of(AuditAction.TIMESHEET_PERIOD_LOCKED)
                .target(AuditTargetType.TIMESHEET_PERIOD, ym.toString(), ym.toString())
                .meta("month", ym.toString()).meta("employees", summary.employees()).meta("days", summary.days())
                .meta("changedDays", summary.changedDays()));
        return new Finished(new LockResponse(ym.toString(), PeriodStatus.LOCKED, lockedAt, actor, summary, warnings,
                false), null);
    }

    private void release(TransactionTemplate tx, LocalDate start, UUID actor) {
        try {
            tx.executeWithoutResult(status -> jdbcTemplate.update("""
                    update timesheet_periods set closing_started_at = null, closing_started_by = null,
                        updated_at = now(), version = version + 1
                    where period_month = ? and status = 'OPEN' and closing_started_by = ?
                    """, start, actor));
        } catch (RuntimeException e) {
            log.warn("Could not release the closing claim of {}", start, e);
        }
    }

    private LockResponse lockedResponse(LocalDate start, YearMonth ym) {
        return jdbcTemplate.queryForObject("""
                select locked_at, locked_by, lock_summary::text as summary from timesheet_periods
                where period_month = ?
                """, (rs, i) -> {
            String json = rs.getString("summary");
            LockSummary summary = json == null ? null : jsonMapper.readValue(json, LockSummary.class);
            OffsetDateTime at = rs.getObject("locked_at", OffsetDateTime.class);
            return new LockResponse(ym.toString(), PeriodStatus.LOCKED, at == null ? null : at.toInstant(),
                    rs.getObject("locked_by", UUID.class), summary, summary == null ? null : summary.warnings(), true);
        }, start);
    }

    // ===== truy vấn dùng chung =====

    // Tập nhân viên được xem (null = tất cả).
    private record Scoped(Set<UUID> ids) {
        boolean empty() {
            return ids != null && ids.isEmpty();
        }

        String clause(String column) {
            return ids == null ? "" : " and " + column + " = any(?)";
        }

        void add(List<Object> args) {
            if (ids != null) {
                args.add(ids.toArray());
            }
        }
    }

    private record EmployeeRange(UUID id, LocalDate from, LocalDate to) {
    }

    private long blockerTotal(LocalDate start, LocalDate end, Scoped scope) {
        return missingOutTotal(start, end, scope) + pendingOvertimeTotal(start, end, scope);
    }

    private long missingOutTotal(LocalDate start, LocalDate end, Scoped scope) {
        List<Object> args = new ArrayList<>(List.of(start, end));
        scope.add(args);
        return queryLong("select count(*) from timesheet_days d where d.status = 'MISSING_OUT' and d.paid_units is null"
                + " and d.work_date between ? and ?" + scope.clause("d.employee_id"), args);
    }

    // Phiếu làm thêm có ngày trong kỳ còn chờ nhân viên đồng ý hoặc chờ duyệt (ot-kpi.md mục 1.7).
    private long pendingOvertimeTotal(LocalDate start, LocalDate end, Scoped scope) {
        List<Object> args = new ArrayList<>(List.of(start, end));
        scope.add(args);
        return queryLong("select count(*) from overtime_requests o where o.status in ('WAIT_EMPLOYEE', 'WAIT_APPROVAL')"
                + " and o.work_date between ? and ?" + scope.clause("o.employee_id"), args);
    }

    private List<Blocker> blockers(LocalDate start, LocalDate end, Scoped scope) {
        List<Object> args = new ArrayList<>(List.of(start, end));
        scope.add(args);
        List<Blocker> result = new ArrayList<>(query("""
                select d.employee_id, e.employee_code, e.full_name, d.office_id, d.work_date
                from timesheet_days d join employees e on e.id = d.employee_id
                where d.status = 'MISSING_OUT' and d.paid_units is null and d.work_date between ? and ?
                """ + scope.clause("d.employee_id") + " order by d.work_date, e.employee_code limit "
                + TimesheetPeriodDtos.MAX_BLOCKERS, (rs, i) -> new Blocker(rs.getObject("employee_id", UUID.class),
                rs.getString("employee_code"), rs.getString("full_name"), rs.getObject("office_id", UUID.class),
                rs.getObject("work_date", LocalDate.class), "MISSING_OUT_UNDECIDED"), args.toArray()));
        int room = TimesheetPeriodDtos.MAX_BLOCKERS - result.size();
        if (room > 0) {
            result.addAll(query("""
                    select o.employee_id, e.employee_code, e.full_name, e.office_id, o.work_date
                    from overtime_requests o join employees e on e.id = o.employee_id
                    where o.status in ('WAIT_EMPLOYEE', 'WAIT_APPROVAL') and o.work_date between ? and ?
                    """ + scope.clause("o.employee_id") + " order by o.work_date, e.employee_code limit " + room,
                    (rs, i) -> new Blocker(rs.getObject("employee_id", UUID.class), rs.getString("employee_code"),
                            rs.getString("full_name"), rs.getObject("office_id", UUID.class),
                            rs.getObject("work_date", LocalDate.class), "PENDING_OVERTIME"), args.toArray()));
        }
        return result;
    }

    private Warnings warnings(LocalDate start, LocalDate end, Scoped scope) {
        if (scope.empty()) {
            return new Warnings(0, 0, 0, 0);
        }
        long explanations = queryLong("select count(*) from attendance_explanations x where x.status = 'PENDING'"
                + " and x.work_date between ? and ?" + scope.clause("x.employee_id"), withScope(scope, start, end));
        long leaves = queryLong("select count(*) from leave_requests r where r.status = 'PENDING'"
                + " and r.start_date <= ? and r.end_date >= ?" + scope.clause("r.employee_id"),
                withScope(scope, end, start))
                + queryLong("select count(*) from remote_work_requests r where r.status = 'PENDING'"
                + " and r.work_date between ? and ?" + scope.clause("r.employee_id"), withScope(scope, start, end));
        long absent = queryLong("select count(*) from timesheet_days d where d.status = 'ABSENT'"
                + " and d.work_date between ? and ?" + scope.clause("d.employee_id") + """
                 and not exists (select 1 from attendance_explanations x where x.employee_id = d.employee_id
                                 and x.work_date = d.work_date and x.status in ('PENDING', 'APPROVED'))
                """, withScope(scope, start, end));
        List<Object> args = new ArrayList<>(List.of(end, start, start, end));
        scope.add(args);
        long withoutRows = queryLong("""
                select count(*) from employees e
                where e.hire_date <= ? and (e.termination_date is null or e.termination_date >= ?)
                  and not exists (select 1 from timesheet_days d where d.employee_id = e.id
                                  and d.work_date between ? and ?)
                """ + scope.clause("e.id"), args);
        return new Warnings(explanations, leaves, absent, withoutRows);
    }

    private static List<Object> withScope(Scoped scope, Object a, Object b) {
        List<Object> args = new ArrayList<>(List.of(a, b));
        scope.add(args);
        return args;
    }

    private long queryLong(String sql, List<Object> args) {
        List<Long> rows = query(sql, (rs, i) -> rs.getLong(1), args.toArray());
        return rows.isEmpty() ? 0 : rows.getFirst();
    }

    private <T> List<T> query(String sql, RowMapper<T> mapper, Object... args) {
        return jdbcTemplate.query(con -> {
            PreparedStatement ps = con.prepareStatement(sql);
            for (int i = 0; i < args.length; i++) {
                if (args[i] instanceof Object[] array) {
                    ps.setArray(i + 1, con.createArrayOf("uuid", array));
                } else {
                    ps.setObject(i + 1, args[i]);
                }
            }
            return ps;
        }, mapper);
    }

    private PeriodStatus statusOf(LocalDate start) {
        List<String> rows = jdbcTemplate.queryForList("select status from timesheet_periods where period_month = ?",
                String.class, start);
        return rows.isEmpty() ? PeriodStatus.OPEN : PeriodStatus.valueOf(rows.getFirst());
    }

    private void ensureRow(YearMonth ym) {
        periodGuard.ensureRow(ym.atDay(1));
    }

    public static YearMonth parseMonth(String month) {
        if (month == null || !MONTH.matcher(month).matches()) {
            throw new BusinessException(ErrorCode.INVALID_PERIOD);
        }
        return YearMonth.parse(month);
    }

    private boolean companyScope() {
        return dataScopeService.scopeOf(MANAGE_PERMISSION).map(s -> s == DataScope.ALL).orElse(false);
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(WorkScheduleService.DEFAULT_ZONE));
    }

    private void requirePermission() {
        if (!currentUserProvider.hasPermission(MANAGE_PERMISSION)) {
            currentUserProvider.require();
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }
}
