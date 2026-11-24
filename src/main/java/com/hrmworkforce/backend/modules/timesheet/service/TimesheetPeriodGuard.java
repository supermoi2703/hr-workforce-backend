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

/*
 Cổng kiểm kỳ công cho mọi đường ghi vào bảng công (việc 2.6, kich-ban-chot-ky.md mục 4.1). Hai chế độ:
  - nghiêm assertOpen: hành động của người dùng (quyết, giải trình, đơn đổi công): kỳ LOCKED thì 409 PERIOD_LOCKED;
  - mềm lockedMonths / isLocked: đường hệ thống (recompute, listener, job, đọc): chỉ cho biết tháng nào đã khóa để bỏ
    qua ngày thuộc tháng đó, không ném lỗi.
 Khóa: cả hai chế độ lấy select ... for share dòng kỳ, còn chốt giữ for update ở bước cuối (TimesheetPeriodService),
 nên chốt chờ mọi lần ghi đang chạy xong và lần ghi đến sau thấy LOCKED. Thứ tự khóa cố định: dòng kỳ trước, khóa
 advisory nhân viên sau; nơi gọi chế độ nghiêm phải gọi TRƯỚC TimesheetService.lockEmployee.
 Chế độ nghiêm tạo lười dòng kỳ (insert ... on conflict do nothing) để có dòng mà khóa; chế độ mềm chỉ đọc dòng có
 sẵn (tháng chưa có dòng là OPEN, G1). Kết quả được nhớ theo giao dịch (một truy vấn mỗi tháng): đã giữ for share thì
 trạng thái không đổi được cho tới hết giao dịch. Phải gọi trong giao dịch ghi (không dùng được trong giao dịch
 chỉ đọc vì Postgres không cho for share ở đó).
 */
@Component
@RequiredArgsConstructor
public class TimesheetPeriodGuard {

    private enum State {
        // Mềm: tháng chưa có dòng, coi là OPEN nhưng chưa giữ khóa (chế độ nghiêm vẫn phải tạo dòng và khóa).
        UNSEEN_OPEN, OPEN, LOCKED
    }

    private final JdbcTemplate jdbcTemplate;

    // Chế độ nghiêm: ném 409 PERIOD_LOCKED nếu bất kỳ ngày nào trong [from, to] thuộc kỳ LOCKED (G9).
    @Transactional(propagation = Propagation.MANDATORY)
    public void assertOpen(LocalDate from, LocalDate to) {
        for (LocalDate month : monthsOf(from, to)) {
            if (strictState(month) == State.LOCKED) {
                throw new BusinessException(ErrorCode.PERIOD_LOCKED,
                        "The timesheet period %s is locked; record a late change for the next period instead"
                                .formatted(month.toString().substring(0, 7)));
            }
        }
    }

    public void assertOpen(LocalDate day) {
        assertOpen(day, day);
    }

    // Chế độ mềm: các tháng (ngày 1) đã LOCKED chạm [from, to].
    @Transactional(propagation = Propagation.MANDATORY)
    public Set<LocalDate> lockedMonths(LocalDate from, LocalDate to) {
        Set<LocalDate> locked = new LinkedHashSet<>();
        for (LocalDate month : monthsOf(from, to)) {
            if (softState(month) == State.LOCKED) {
                locked.add(month);
            }
        }
        return locked;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public boolean isLocked(LocalDate day) {
        return softState(monthStart(day)) == State.LOCKED;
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

    private State strictState(LocalDate month) {
        Map<LocalDate, State> cache = cache();
        State known = cache == null ? null : cache.get(month);
        if (known == State.OPEN || known == State.LOCKED) {
            return known;
        }
        jdbcTemplate.update("""
                insert into timesheet_periods (period_month, start_date, end_date) values (?, ?, ?)
                on conflict (period_month) do nothing
                """, month, month, month.plusMonths(1).minusDays(1));
        State state = readLocked(month);
        if (cache != null) {
            cache.put(month, state);
        }
        return state;
    }

    private State softState(LocalDate month) {
        Map<LocalDate, State> cache = cache();
        State known = cache == null ? null : cache.get(month);
        if (known != null) {
            return known;
        }
        List<String> rows = jdbcTemplate.queryForList(
                "select status from timesheet_periods where period_month = ? for share", String.class, month);
        State state = rows.isEmpty() ? State.UNSEEN_OPEN : "LOCKED".equals(rows.getFirst()) ? State.LOCKED : State.OPEN;
        if (cache != null) {
            cache.put(month, state);
        }
        return state;
    }

    private State readLocked(LocalDate month) {
        String status = jdbcTemplate.queryForObject(
                "select status from timesheet_periods where period_month = ? for share", String.class, month);
        return "LOCKED".equals(status) ? State.LOCKED : State.OPEN;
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
            public void afterCompletion(int status) {
                TransactionSynchronizationManager.unbindResourceIfPossible(TimesheetPeriodGuard.this);
            }
        });
        return created;
    }
}
