package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.BatchItemResult;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionChoice;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.PendingDecisionDay;
import static com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.MAX_BATCH;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog.Action;
import com.hrmworkforce.backend.modules.timesheet.enums.PaidUnitsSource;
import com.hrmworkforce.backend.modules.timesheet.enums.TimesheetStatus;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetChangeLogService.Entry;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.sql.PreparedStatement;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/*
 HR quyết công ngày thiếu giờ ra (MISSING_OUT; TS-08, TS-25, TS-35..TS-38, Q6, Q9, KG-30..KG-52). Luồng một ngày, cùng
 một giao dịch:
  kiểm đầu vào, quyền attendance:manage, không quyết công chính mình (TS-37), phạm vi dữ liệu (TS-43)
  -> khóa advisory theo nhân viên (TimesheetService.lockEmployee)
  -> đọc LẠI trạng thái ngày và quyết định hiện hành dưới khóa
  -> ghi quyết định mới (đổi quyết định: dòng cũ is_current = false, superseded_by trỏ dòng mới)
  -> TimesheetService.recompute cho đúng ngày đó (paid_units thành 1 / 0,5 / 0, status vẫn MISSING_OUT, kèm decision_id)
  -> ghi vết DECISION_SET / DECISION_CHANGED (trước / sau, lý do).
 Hai HR cùng quyết một ngày: người sau (đọc sau khi người trước commit) thấy quyết định hiện hành mà request không kèm
 đúng currentDecisionId thì nhận 409; unique index uk_timesheet_day_decisions_current là chốt chặn cuối.
 Quyết định thắng đơn nghỉ / WFH duyệt sau: do TimesheetDayResolver (chỉ gắn needs_review), service này không xử lý.
 Quyết hàng loạt: mỗi ngày một giao dịch (dùng chung giao dịch ngoài nếu có), ngày lỗi báo lỗi riêng, ngày khác
 vẫn thành công. Mọi kiểm tra chạy trước khi ghi nên ngày lỗi không để lại dòng nào.
 Quyết xong thì giải trình đang chờ của ngày đó (đường HR) được đóng thành REJECTED cùng giao dịch (closePendingExplanation).
 Giả định: quyết lại đúng lựa chọn đang hiện hành bị từ chối (400, không tạo dòng thừa); lý do là của từng ngày;
 kỳ đã LOCKED thì 409 PERIOD_LOCKED (TimesheetPeriodGuard.assertOpen, lấy trước khóa nhân viên).
 */
@Service
@RequiredArgsConstructor
public class MissingOutDecisionService {

    static final String MANAGE_PERMISSION = "attendance:manage";
    static final int MAX_PENDING = 500;
    static final int MAX_REASON_LENGTH = 1000;
    static final String REF_TYPE = "DAY_DECISION";

    private static final String DAY_STATE = """
            select status, paid_units, paid_units_source, decision_id, first_in, last_out, late_minutes, leave_part,
                   office_id, needs_review
            from timesheet_days where employee_id = ? and work_date = ?
            """;

    private static final String CURRENT_DECISION = """
            select id, choice from timesheet_day_decisions
            where employee_id = ? and work_date = ? and is_current and superseded_by is null
            """;

    private final JdbcTemplate jdbcTemplate;
    private final TimesheetService timesheetService;
    private final TimesheetPeriodGuard periodGuard;
    private final TimesheetChangeLogService changeLogService;
    private final EmployeeQueryService employeeQueryService;
    private final WorkScheduleService workScheduleService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final PlatformTransactionManager transactionManager;

    private record DayState(TimesheetStatus status, BigDecimal paidUnits, PaidUnitsSource source, UUID decisionId,
                            Instant firstIn, Instant lastOut, int lateMinutes, String leavePart, UUID officeId,
                            boolean needsReview) {
    }

    private record CurrentDecision(UUID id, DecisionChoice choice) {
    }

    /*
     Hàng chờ: các ngày MISSING_OUT chưa quyết (paid_units null) của người trong phạm vi dữ liệu của người gọi. Chỉ đọc
     dòng đã lưu. officeId, from, to là bộ lọc tùy chọn (HR một văn phòng chọn văn phòng khác thì ra rỗng).
     */
    @Transactional(readOnly = true)
    public List<PendingDecisionDay> pending(UUID officeId, LocalDate from, LocalDate to) {
        requirePermission();
        if (from != null && to != null && to.isBefore(from)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "from must not be after to");
        }
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(MANAGE_PERMISSION);
        if (visible.isPresent() && visible.get().isEmpty()) {
            return List.of();
        }
        StringBuilder sql = new StringBuilder("""
                select d.employee_id, e.employee_code, e.full_name, d.office_id, d.work_date, d.first_in,
                       d.late_minutes, d.outside_office
                from timesheet_days d join employees e on e.id = d.employee_id
                where d.status = 'MISSING_OUT' and d.paid_units is null
                """);
        List<Object> args = new ArrayList<>();
        if (visible.isPresent()) {
            sql.append(" and d.employee_id = any(?)");
            args.add(visible.get().toArray());
        }
        if (officeId != null) {
            sql.append(" and d.office_id = ?");
            args.add(officeId);
        }
        if (from != null) {
            sql.append(" and d.work_date >= ?");
            args.add(from);
        }
        if (to != null) {
            sql.append(" and d.work_date <= ?");
            args.add(to);
        }
        sql.append(" order by d.work_date, e.employee_code limit ").append(MAX_PENDING);
        return jdbcTemplate.query(con -> {
            PreparedStatement ps = con.prepareStatement(sql.toString());
            for (int i = 0; i < args.size(); i++) {
                Object arg = args.get(i);
                if (arg instanceof Object[] array) {
                    ps.setArray(i + 1, con.createArrayOf("uuid", array));
                } else {
                    ps.setObject(i + 1, arg);
                }
            }
            return ps;
        }, (rs, n) -> new PendingDecisionDay(rs.getObject("employee_id", UUID.class), rs.getString("employee_code"),
                rs.getString("full_name"), rs.getObject("office_id", UUID.class),
                rs.getObject("work_date", LocalDate.class), instant(rs.getObject("first_in", OffsetDateTime.class)),
                rs.getInt("late_minutes"), rs.getBoolean("outside_office")));
    }

    // Quyết (hoặc đổi quyết định) một ngày. Lỗi thì ném BusinessException và không ghi gì.
    @Transactional
    public DecisionResponse decide(DecisionRequest request) {
        return apply(request);
    }

    /*
     Quyết nhiều ngày, từng ngày độc lập: kết quả theo đúng thứ tự đầu vào; ngày lỗi có errorCode, httpStatus và
     message, các ngày khác vẫn thành công.
     */
    public List<BatchItemResult> decideBatch(List<DecisionRequest> items) {
        if (items == null || items.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "At least one day is required");
        }
        if (items.size() > MAX_BATCH) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Too many days in one batch");
        }
        requirePermission();
        // REQUIRED: mỗi ngày một giao dịch khi chạy riêng, dùng chung giao dịch ngoài nếu có. Lỗi nghiệp vụ được bắt
        // ngay trong giao dịch (apply kiểm xong mới ghi nên ngày lỗi không để lại gì) để không đánh dấu rollback-only.
        TransactionTemplate each = new TransactionTemplate(transactionManager);
        List<BatchItemResult> results = new ArrayList<>();
        for (DecisionRequest item : items) {
            if (item == null) {
                results.add(new BatchItemResult(null, null, false, null, ErrorCode.VALIDATION_ERROR.getCode(),
                        ErrorCode.VALIDATION_ERROR.getHttpStatus().value(), "Item is required"));
                continue;
            }
            results.add(each.execute(status -> {
                try {
                    return new BatchItemResult(item.employeeId(), item.workDate(), true, apply(item), null, 200, null);
                } catch (BusinessException e) {
                    return new BatchItemResult(item.employeeId(), item.workDate(), false, null,
                            e.getErrorCode().getCode(), e.getErrorCode().getHttpStatus().value(), e.getMessage());
                }
            }));
        }
        return results;
    }

    private DecisionResponse apply(DecisionRequest request) {
        if (request == null || request.employeeId() == null || request.workDate() == null
                || request.choice() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Employee, work date and choice are required");
        }
        String reason = request.reason() == null ? "" : request.reason().strip();
        if (reason.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Reason is required");
        }
        if (reason.length() > MAX_REASON_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Reason must be at most %d characters".formatted(MAX_REASON_LENGTH));
        }
        requirePermission();
        UUID employeeId = request.employeeId();
        LocalDate day = request.workDate();
        // TS-37: HR không quyết công của chính mình (HR khác, hoặc HR toàn công ty, quyết thay).
        if (currentUserProvider.employeeId().filter(employeeId::equals).isPresent()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "You cannot decide your own timesheet day");
        }
        dataScopeService.requireAccess(MANAGE_PERMISSION, employeeId);
        EmployeeSummary employee = employeeQueryService.findById(employeeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Employee not found"));

        // Khóa kỳ trước, khóa nhân viên sau (thứ tự cố định); kỳ đã LOCKED thì 409 PERIOD_LOCKED, không ghi gì.
        periodGuard.assertOpen(employeeId, day);
        // Từ đây mọi đọc đều dưới khóa của nhân viên: người đến sau thấy kết quả của người trước.
        timesheetService.lockEmployee(employeeId);
        DayState before = readDay(employeeId, day);
        LocalDate today = workScheduleService.today(employee);
        if (day.isBefore(today) && (before == null || before.status() == TimesheetStatus.IN_PROGRESS)) {
            // Ngày chưa từng được tính, hoặc job đầu ngày chưa chuyển IN_PROGRESS sang MISSING_OUT.
            timesheetService.recompute(employeeId, day);
            before = readDay(employeeId, day);
        }
        if (before == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "This day is not a missing check-out day");
        }
        if (before.status() != TimesheetStatus.MISSING_OUT) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Only a MISSING_OUT day can be decided, this day is " + before.status());
        }
        if (before.source() == PaidUnitsSource.HR_ADJUST) {
            throw new BusinessException(ErrorCode.CONFLICT, "HR has already adjusted the paid units for this day");
        }
        boolean halfLeave = "MORNING".equals(before.leavePart()) || "AFTERNOON".equals(before.leavePart());
        if (halfLeave && request.choice() == DecisionChoice.FULL) {
            // TS-25: nghỉ nửa ngày thì chỉ chọn đủ phần làm (NỬA, 0,5) hoặc 0.
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "A half-day leave day only allows HALF (full working part) or ZERO");
        }

        CurrentDecision current = currentDecision(employeeId, day);
        if (current != null && !current.id().equals(request.currentDecisionId())) {
            throw new BusinessException(ErrorCode.CONFLICT, "This day has already been decided, reload and retry");
        }
        if (current == null && request.currentDecisionId() != null) {
            throw new BusinessException(ErrorCode.CONFLICT, "The decision you are changing no longer exists");
        }
        if (current != null && current.choice() == request.choice()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "The decision is unchanged");
        }

        UUID actor = currentUserProvider.userId();
        UUID explanationId = latestExplanation(employeeId, day);
        if (current != null) {
            // Gỡ cờ hiện hành của dòng cũ trước khi chèn dòng mới (unique index một dòng hiện hành).
            jdbcTemplate.update("update timesheet_day_decisions set is_current = false, updated_at = now(), "
                    + "updated_by = ?, version = version + 1 where id = ?", actor, current.id());
        }
        UUID decisionId = jdbcTemplate.queryForObject("""
                insert into timesheet_day_decisions (employee_id, work_date, choice, paid_units, reason, no_explanation,
                                                     explanation_id, created_by, updated_by)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?) returning id
                """, UUID.class, employeeId, day, request.choice().name(), request.choice().units(), reason,
                explanationId == null, explanationId, actor, actor);
        if (current != null) {
            jdbcTemplate.update("update timesheet_day_decisions set superseded_by = ? where id = ?", decisionId,
                    current.id());
        }

        // Cùng giao dịch, dưới khóa đang giữ (REQUIRED, không REQUIRES_NEW).
        timesheetService.recompute(employeeId, day);
        DayState after = readDay(employeeId, day);
        if (after == null || !decisionId.equals(after.decisionId()) || after.paidUnits() == null) {
            throw new IllegalStateException("Decision " + decisionId + " was not applied to " + employeeId + " " + day);
        }

        changeLogService.append(new Entry(employeeId, day, employee.officeId(),
                current == null ? Action.DECISION_SET : Action.DECISION_CHANGED, actor, snapshot(before),
                snapshot(after), before.source(), after.source(), reason, REF_TYPE, decisionId));
        closePendingExplanation(employee, day, actor, request.choice(), reason, after);
        return new DecisionResponse(decisionId, employeeId, day, request.choice(), after.paidUnits(), after.status(),
                current != null, after.needsReview());
    }

    /*
     HR đã quyết ngày này thì giải trình đang chờ ở đường HR (approval_request_id null) không còn gì để duyệt: đóng
     thành REJECTED (không phải WITHDRAWN: người rút là nhân viên) cùng giao dịch, dưới khóa đang giữ, có vết
     EXPLAIN_REJECTED kèm lý do tự động. Quyết định vẫn là nguồn công; ngày công không đổi thêm.
     */
    private void closePendingExplanation(EmployeeSummary employee, LocalDate day, UUID actor, DecisionChoice choice,
                                         String reason, DayState after) {
        List<UUID> pending = jdbcTemplate.query("""
                select id from attendance_explanations
                where employee_id = ? and work_date = ? and status = 'PENDING' and approval_request_id is null
                """, (rs, n) -> rs.getObject("id", UUID.class), employee.id(), day);
        for (UUID explanationId : pending) {
            jdbcTemplate.update("update attendance_explanations set status = 'REJECTED', updated_at = now(), "
                    + "updated_by = ?, version = version + 1 where id = ?", actor, explanationId);
            changeLogService.append(new Entry(employee.id(), day, employee.officeId(), Action.EXPLAIN_REJECTED, actor,
                    snapshot(after), snapshot(after), after.source(), after.source(),
                    "Closed automatically: HR decided " + choice + " for this day. " + reason,
                    AttendanceExplanationApprovalHandler.REF_TYPE, explanationId));
        }
    }

    private void requirePermission() {
        if (!currentUserProvider.hasPermission(MANAGE_PERMISSION)) {
            currentUserProvider.require();
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private DayState readDay(UUID employeeId, LocalDate day) {
        List<DayState> rows = jdbcTemplate.query(DAY_STATE, (rs, n) -> new DayState(
                TimesheetStatus.valueOf(rs.getString("status")), rs.getBigDecimal("paid_units"),
                PaidUnitsSource.valueOf(rs.getString("paid_units_source")), rs.getObject("decision_id", UUID.class),
                instant(rs.getObject("first_in", OffsetDateTime.class)),
                instant(rs.getObject("last_out", OffsetDateTime.class)), rs.getInt("late_minutes"),
                rs.getString("leave_part"), rs.getObject("office_id", UUID.class), rs.getBoolean("needs_review")),
                employeeId, day);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private CurrentDecision currentDecision(UUID employeeId, LocalDate day) {
        List<CurrentDecision> rows = jdbcTemplate.query(CURRENT_DECISION, (rs, n) -> new CurrentDecision(
                rs.getObject("id", UUID.class), DecisionChoice.valueOf(rs.getString("choice"))), employeeId, day);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private UUID latestExplanation(UUID employeeId, LocalDate day) {
        List<UUID> rows = jdbcTemplate.query("""
                select id from attendance_explanations
                where employee_id = ? and work_date = ? and is_current and status <> 'WITHDRAWN'
                order by created_at desc limit 1
                """, (rs, n) -> rs.getObject("id", UUID.class), employeeId, day);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static Map<String, Object> snapshot(DayState s) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("status", s.status().name());
        values.put("paid_units", s.paidUnits());
        values.put("first_in", s.firstIn() == null ? null : s.firstIn().toString());
        values.put("last_out", s.lastOut() == null ? null : s.lastOut().toString());
        values.put("late_minutes", s.lateMinutes());
        return values;
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
