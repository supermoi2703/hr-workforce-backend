package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetConfirmationDtos;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetConfirmationDtos.Confirmation;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetConfirmationDtos.ConfirmationSummary;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetConfirmationDtos.Dispute;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetConfirmationDtos.MyConfirmationResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetConfirmationDtos.RespondRequest;
import com.hrmworkforce.backend.modules.timesheet.enums.ConfirmationKind;
import com.hrmworkforce.backend.modules.timesheet.enums.PeriodStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/*
 Nhân viên xác nhận / thắc mắc bảng công tháng trước khi HR chốt (docs/06 B5 bước 3). Trả lời được từ khi tháng kết thúc
 tới khi kỳ bị chốt; trả lời lại thì ghi đè câu cũ. Thắc mắc không chặn chốt: HR xem ở trang Kỳ công, sửa công nếu cần
 rồi ghi kết quả xử lý. HR không xử lý thắc mắc của chính mình.
 */
@Service
@RequiredArgsConstructor
public class TimesheetConfirmationService {

    private static final String MANAGE = MissingOutDecisionService.MANAGE_PERMISSION;

    // Người có làm trong tháng, cùng điều kiện với lúc chốt kỳ.
    private static final String EMPLOYED = """
             e.hire_date <= :end and (e.termination_date is null or e.termination_date >= :start)
            """;
    private static final String CURRENT_UNITS = """
            coalesce((select sum(d.paid_units) from timesheet_days d
                      where d.employee_id = e.id and d.work_date between :start and :end), 0)
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final TimesheetService timesheetService;
    private final TimesheetPeriodService periodService;
    private final TimesheetPeriodGuard periodGuard;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final Clock clock;

    // ===== nhân viên =====

    @Transactional(readOnly = true)
    public MyConfirmationResponse mine(String month) {
        return view(currentUserProvider.requireEmployeeId(), TimesheetPeriodService.parseMonth(month));
    }

    @Transactional
    public MyConfirmationResponse respond(String month, RespondRequest request) {
        UUID employeeId = currentUserProvider.requireEmployeeId();
        YearMonth ym = TimesheetPeriodService.parseMonth(month);
        String note = request.kind() == ConfirmationKind.DISPUTE
                ? TimesheetChangeLogService.requiredReason(request.note())
                : request.note() == null || request.note().isBlank() ? null : request.note().strip();
        if (!ended(ym)) {
            throw new BusinessException(ErrorCode.PERIOD_NOT_ENDED,
                    "The timesheet can only be confirmed after the month has ended");
        }
        MapSqlParameterSource params = params(ym).addValue("employee", employeeId);
        if (!employed(params)) {
            throw new BusinessException(ErrorCode.INVALID_PERIOD, "You were not employed in this month");
        }
        // Khóa dòng kỳ trước (chờ / thấy lần chốt đang chạy) rồi mới tính lại để lưu đúng tổng công đang có.
        periodGuard.assertOpen(ym.atDay(1), ym.atEndOfMonth());
        timesheetService.recompute(employeeId, ym.atDay(1), ym.atEndOfMonth());
        jdbc.update("""
                insert into timesheet_confirmations (employee_id, period_month, kind, note, paid_units)
                select e.id, :start, :kind, :note, %s from employees e where e.id = :employee
                on conflict (employee_id, period_month) do update set kind = excluded.kind, note = excluded.note,
                    paid_units = excluded.paid_units, responded_at = now(), handled_note = null, handled_by = null,
                    handled_at = null
                """.formatted(CURRENT_UNITS), params.addValue("kind", request.kind().name()).addValue("note", note));
        return view(employeeId, ym);
    }

    // ===== HR =====

    @Transactional(readOnly = true)
    public ConfirmationSummary summary(String month) {
        requireManage();
        YearMonth ym = TimesheetPeriodService.parseMonth(month);
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(MANAGE);
        if (visible.isPresent() && visible.get().isEmpty()) {
            return new ConfirmationSummary(ym.toString(), 0, 0, 0, 0, 0, List.of());
        }
        MapSqlParameterSource params = params(ym);
        String scope = visible.map(ids -> {
            params.addValue("ids", ids);
            return " and e.id in (:ids)";
        }).orElse("");
        List<Dispute> disputes = jdbc.query("""
                select c.id, e.id as employee_id, e.employee_code, e.full_name, c.note, c.paid_units as responded_units,
                       %s as current_units, c.responded_at, c.handled_note, c.handled_at,
                       coalesce(h.full_name, u.email) as handled_by_name
                from timesheet_confirmations c join employees e on e.id = c.employee_id
                left join users u on u.id = c.handled_by left join employees h on h.id = u.employee_id
                where c.period_month = :start and c.kind = 'DISPUTE'%s
                order by (c.handled_at is not null), c.responded_at, c.id limit %d
                """.formatted(CURRENT_UNITS, scope, TimesheetConfirmationDtos.MAX_DISPUTES), params,
                (rs, i) -> new Dispute(rs.getObject("id", UUID.class), rs.getObject("employee_id", UUID.class),
                        rs.getString("employee_code"), rs.getString("full_name"), rs.getString("note"),
                        rs.getBigDecimal("responded_units"), rs.getBigDecimal("current_units"),
                        instant(rs, "responded_at"), rs.getString("handled_note"), rs.getString("handled_by_name"),
                        instant(rs, "handled_at")));
        return jdbc.queryForObject("""
                select count(*) as employees,
                       count(*) filter (where c.kind = 'CONFIRM') as confirmed,
                       count(*) filter (where c.kind = 'CONFIRM' and c.paid_units <> x.units) as changed,
                       count(*) filter (where c.kind = 'DISPUTE') as disputed,
                       count(*) filter (where c.kind = 'DISPUTE' and c.handled_at is null) as open_disputes
                from employees e
                left join timesheet_confirmations c on c.employee_id = e.id and c.period_month = :start
                cross join lateral (select case when c.kind = 'CONFIRM' then %s end as units) x
                where %s%s
                """.formatted(CURRENT_UNITS, EMPLOYED, scope), params,
                (rs, i) -> new ConfirmationSummary(ym.toString(), rs.getLong("employees"), rs.getLong("confirmed"),
                        rs.getLong("changed"), rs.getLong("disputed"), rs.getLong("open_disputes"), disputes));
    }

    // Ghi kết quả xử lý một thắc mắc. Không tự sửa công: HR sửa ở Lịch đội trước rồi trả lời tại đây.
    @Transactional
    public void handle(UUID id, String rawNote) {
        requireManage();
        String note = TimesheetChangeLogService.requiredReason(rawNote);
        MapSqlParameterSource params = new MapSqlParameterSource("id", id);
        UUID employeeId = jdbc.queryForList("select employee_id from timesheet_confirmations where id = :id", params,
                UUID.class).stream().findFirst().orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND));
        if (currentUserProvider.employeeId().filter(employeeId::equals).isPresent()) {
            throw new BusinessException(ErrorCode.SELF_ADJUST_FORBIDDEN);
        }
        if (!dataScopeService.canAccessEmployee(MANAGE, employeeId)) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND);
        }
        int updated = jdbc.update("""
                update timesheet_confirmations set handled_note = :note, handled_by = :actor, handled_at = now()
                where id = :id and kind = 'DISPUTE' and handled_at is null
                """, params.addValue("note", note).addValue("actor", currentUserProvider.userId()));
        if (updated == 0) {
            throw new BusinessException(ErrorCode.TIMESHEET_DISPUTE_HANDLED);
        }
    }

    // ===== dùng chung =====

    private MyConfirmationResponse view(UUID employeeId, YearMonth ym) {
        MapSqlParameterSource params = params(ym).addValue("employee", employeeId);
        PeriodStatus status = periodService.status(ym.toString()).status();
        BigDecimal units = jdbc.queryForObject("select %s from employees e where e.id = :employee"
                .formatted(CURRENT_UNITS), params, BigDecimal.class);
        Confirmation confirmation = jdbc.query("""
                select kind, note, paid_units, responded_at, handled_note, handled_at from timesheet_confirmations
                where employee_id = :employee and period_month = :start
                """, params, (rs, i) -> new Confirmation(ConfirmationKind.valueOf(rs.getString("kind")),
                rs.getString("note"), rs.getBigDecimal("paid_units"), instant(rs, "responded_at"),
                rs.getString("handled_note"), instant(rs, "handled_at"))).stream().findFirst().orElse(null);
        return new MyConfirmationResponse(ym.toString(), status,
                status == PeriodStatus.OPEN && ended(ym) && employed(params), units,
                confirmation != null && confirmation.respondedPaidUnits().compareTo(units) != 0, confirmation);
    }

    private boolean employed(MapSqlParameterSource params) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "select exists (select 1 from employees e where e.id = :employee and " + EMPLOYED + ")", params,
                Boolean.class));
    }

    // Hết tháng theo múi giờ mặc định của hệ thống, cùng cách tính với lúc chốt kỳ.
    private boolean ended(YearMonth ym) {
        return LocalDate.now(clock.withZone(WorkScheduleService.DEFAULT_ZONE)).isAfter(ym.atEndOfMonth());
    }

    private void requireManage() {
        if (!currentUserProvider.require().hasPermission(MANAGE)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private static MapSqlParameterSource params(YearMonth ym) {
        return new MapSqlParameterSource("start", ym.atDay(1)).addValue("end", ym.atEndOfMonth());
    }

    private static Instant instant(ResultSet rs, String column) throws SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
}
