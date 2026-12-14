package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

// Mọi đường ghi giữ FOR SHARE dòng kỳ trước khi kiểm tra đóng băng.
@Component
@RequiredArgsConstructor
public class TimesheetPeriodGuard {

    private enum State {
        OPEN, LOCKED
    }

    private final JdbcTemplate jdbcTemplate;

    @Transactional(propagation = Propagation.MANDATORY)
    public void assertOpen(UUID employeeId, LocalDate from, LocalDate to) {
        assertPeriodsOpen(from, to);
        assertNotFrozen(employeeId, from, to);
    }

    public void assertOpen(UUID employeeId, LocalDate day) {
        assertOpen(employeeId, day, day);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void assertOfficeOpen(UUID officeId, LocalDate from, LocalDate to) {
        assertPeriodsOpen(from, to);
        if (Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                select exists (
                    select 1 from timesheet_office_closings c
                    join timesheet_office_closing_employees f on f.closing_id = c.id
                    where c.office_id = ? and c.period_month between ? and ?
                )
                """, Boolean.class, officeId, monthStart(from), monthStart(to)))) {
            throw new BusinessException(ErrorCode.OFFICE_TIMESHEET_CLOSED);
        }
    }

    void assertPeriodsOpen(LocalDate from, LocalDate to) {
        Set<LocalDate> locked = lockedMonths(from, to);
        if (!locked.isEmpty()) {
            throw new BusinessException(ErrorCode.PERIOD_LOCKED,
                    "The timesheet period %s is locked; record a late change for the next period instead"
                            .formatted(locked.iterator().next().toString().substring(0, 7)));
        }
    }

    // Duyệt phép, giải trình, OT giữ hành vi cũ của kỳ LOCKED.
    @Transactional(propagation = Propagation.MANDATORY)
    public void assertNotFrozen(UUID employeeId, LocalDate from, LocalDate to) {
        lockedMonths(from, to);
        if (Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                select exists (
                    select 1 from timesheet_office_closing_employees f
                    join timesheet_periods p using (period_month)
                    where f.employee_id = ? and f.period_month between ? and ? and p.status = 'OPEN'
                )
                """, Boolean.class, employeeId, monthStart(from), monthStart(to)))) {
            throw new BusinessException(ErrorCode.OFFICE_TIMESHEET_CLOSED);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Set<LocalDate> lockedMonths(LocalDate from, LocalDate to) {
        Set<LocalDate> locked = new LinkedHashSet<>();
        for (LocalDate month : monthsOf(from, to)) {
            if (lockShared(month) == State.LOCKED) {
                locked.add(month);
            }
        }
        return locked;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean isLocked(LocalDate day) {
        return lockShared(monthStart(day)) == State.LOCKED;
    }

    // Bên gọi đã giữ khóa dòng kỳ. Đọc một lần cho cả lô.
    Map<UUID, Set<LocalDate>> frozenMonths(List<UUID> employees, LocalDate from, LocalDate to) {
        Map<UUID, Set<LocalDate>> frozen = new HashMap<>();
        jdbcTemplate.query(con -> {
            var statement = con.prepareStatement("""
                    select employee_id, period_month from timesheet_office_closing_employees
                    where period_month between ? and ? and employee_id = any(?)
                    """);
            statement.setObject(1, monthStart(from));
            statement.setObject(2, monthStart(to));
            statement.setArray(3, con.createArrayOf("uuid", employees.toArray()));
            return statement;
        }, (org.springframework.jdbc.core.RowCallbackHandler) rs ->
                frozen.computeIfAbsent(rs.getObject("employee_id", UUID.class), id -> new LinkedHashSet<>())
                        .add(rs.getObject("period_month", LocalDate.class)));
        return frozen;
    }

    boolean isFrozenSnapshot(UUID employeeId, LocalDate day) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                select exists (select 1 from timesheet_office_closing_employees
                               where period_month = ? and employee_id = ?)
                """, Boolean.class, monthStart(day), employeeId));
    }

    boolean isLockedSnapshot(LocalDate day) {
        return Boolean.TRUE.equals(jdbcTemplate.queryForObject("""
                select exists (select 1 from timesheet_periods where period_month = ? and status = 'LOCKED')
                """, Boolean.class, monthStart(day)));
    }

    // Quên trạng thái đã nhớ của một tháng trong giao dịch hiện tại (chốt vừa đổi trạng thái kỳ trong chính giao dịch này).
    public void forget(LocalDate month) {
        Map<LocalDate, State> cache = cache();
        if (cache != null) {
            cache.remove(month);
        }
    }

    public static LocalDate monthStart(LocalDate day) {
        return day.withDayOfMonth(1);
    }

    private static List<LocalDate> monthsOf(LocalDate from, LocalDate to) {
        List<LocalDate> months = new java.util.ArrayList<>();
        for (LocalDate m = monthStart(from); !m.isAfter(to); m = m.plusMonths(1)) {
            months.add(m);
        }
        return months;
    }

    void ensureRow(LocalDate month) {
        jdbcTemplate.update("""
                insert into timesheet_periods (period_month, start_date, end_date)
                select ?, ?, ? where not exists (select 1 from timesheet_periods where period_month = ?)
                on conflict (period_month) do nothing
                """, month, month, month.plusMonths(1).minusDays(1), month);
    }

    private State lockShared(LocalDate month) {
        Map<LocalDate, State> cache = cache();
        State known = cache == null ? null : cache.get(month);
        if (known != null) {
            return known;
        }
        ensureRow(month);
        String status = jdbcTemplate.queryForObject(
                "select status from timesheet_periods where period_month = ? for share", String.class, month);
        State state = "LOCKED".equals(status) ? State.LOCKED : State.OPEN;
        if (cache != null) {
            cache.put(month, state);
        }
        return state;
    }

    // Bộ nhớ theo giao dịch hiện tại; null nếu không có đồng bộ giao dịch (không nhớ, mỗi lần hỏi lại).
    @SuppressWarnings("unchecked")
    private Map<LocalDate, State> cache() {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return null;
        }
        Object bound = TransactionSynchronizationManager.getResource(this);
        if (bound != null) {
            return (Map<LocalDate, State>) bound;
        }
        Map<LocalDate, State> created = new HashMap<>();
        TransactionSynchronizationManager.bindResource(this, created);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void suspend() {
                TransactionSynchronizationManager.unbindResource(TimesheetPeriodGuard.this);
            }

            @Override
            public void resume() {
                TransactionSynchronizationManager.bindResource(TimesheetPeriodGuard.this, created);
            }

            @Override
            public void afterCompletion(int status) {
                TransactionSynchronizationManager.unbindResourceIfPossible(TimesheetPeriodGuard.this);
            }
        });
        return created;
    }
}
