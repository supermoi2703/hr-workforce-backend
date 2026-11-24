package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.TimesheetDayResponse;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog.Action;
import com.hrmworkforce.backend.modules.timesheet.enums.PaidUnitsSource;
import com.hrmworkforce.backend.modules.timesheet.repository.TimesheetChangeLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/*
 Ghi vết thay đổi bảng công (TS-42, TS-38): mỗi lần giải trình / quyết định / sự cố / sửa công là một dòng mới, không
 sửa, không xóa. Các lượt quyết công, giải trình, sửa công gọi append trong cùng giao dịch với thay đổi của chúng (nên
 bắt buộc có giao dịch). TimesheetService.recompute KHÔNG ghi vết (đã chốt): chỉ tính lại, không phải quyết định của ai.
 Hàm đọc không kiểm tra phạm vi dữ liệu; nơi gọi (controller / service của HR) phải kiểm trước.
 */
@Service
@RequiredArgsConstructor
public class TimesheetChangeLogService {

    static final int MAX_REASON_LENGTH = 1000;
    static final int MAX_RANGE_DAYS = 366;
    // Hành động bắt buộc có lý do: giải trình (nhập lý do), HR quyết / sửa công (TS-35, TS-41), sự cố (TS-40).
    static final Set<Action> REASON_REQUIRED = EnumSet.of(Action.EXPLAIN_SUBMIT, Action.DECISION_SET,
            Action.DECISION_CHANGED, Action.INCIDENT_CREATE, Action.MANUAL_ADJUST, Action.ADJUST_NEXT_PERIOD);

    // before / after: các trường trước và sau (status, paid_units, first_in, last_out, late_minutes), null nếu không có.
    public record Entry(UUID employeeId, LocalDate workDate, UUID officeId, Action action, UUID actorUserId,
                        Map<String, Object> before, Map<String, Object> after, PaidUnitsSource sourceBefore,
                        PaidUnitsSource sourceAfter, String reason, String refType, UUID refId) {
    }

    private final TimesheetChangeLogRepository repository;
    private final JsonMapper jsonMapper;
    private final Clock clock;
    private final JdbcTemplate jdbcTemplate;

    // Thêm một dòng vết. Chung giao dịch với thay đổi được ghi vết (MANDATORY): hoàn tác thì vết cũng không còn.
    @Transactional(propagation = Propagation.MANDATORY)
    public TimesheetChangeLog append(Entry e) {
        return repository.save(new TimesheetChangeLog(e.employeeId(), e.workDate(), e.officeId(), e.action(),
                e.actorUserId(), json(e.before()), json(e.after()), e.sourceBefore(), e.sourceAfter(), validate(e),
                e.refType(), e.refId(), clock.instant()));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void appendBatch(List<Entry> entries) {
        if (entries.isEmpty()) {
            return;
        }
        OffsetDateTime at = clock.instant().atOffset(ZoneOffset.UTC);
        jdbcTemplate.batchUpdate("""
                insert into timesheet_change_log
                    (employee_id, work_date, office_id, action, actor_user_id, before_json, after_json,
                     time_source_before, time_source_after, reason, ref_type, ref_id, created_at)
                values (?, ?, ?, ?, ?, cast(? as jsonb), cast(? as jsonb), ?, ?, ?, ?, ?, ?)
                """, entries.stream().map(e -> new Object[] {
                e.employeeId(), e.workDate(), e.officeId(), e.action().name(), e.actorUserId(),
                json(e.before()), json(e.after()), name(e.sourceBefore()), name(e.sourceAfter()), validate(e),
                e.refType(), e.refId(), at
        }).toList());
    }

    private static String name(PaidUnitsSource source) {
        return source == null ? null : source.name();
    }

    static String requiredReason(String value) {
        String trimmed = value == null ? "" : value.strip();
        if (trimmed.isEmpty()) {
            throw new BusinessException(ErrorCode.REASON_REQUIRED);
        }
        checkLength(trimmed);
        return trimmed;
    }

    private static String validate(Entry e) {
        if (e.employeeId() == null || e.workDate() == null || e.action() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Employee, work date and action are required");
        }
        String reason = e.reason() == null || e.reason().isBlank() ? null : e.reason().strip();
        if (reason == null && REASON_REQUIRED.contains(e.action())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Reason is required for " + e.action());
        }
        checkLength(reason);
        return reason;
    }

    private static void checkLength(String reason) {
        if (reason != null && reason.length() > MAX_REASON_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Reason must be at most %d characters".formatted(MAX_REASON_LENGTH));
        }
    }

    static Map<String, Object> snapshot(TimesheetDayResponse day) {
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("status", day.status().name());
        values.put("paid_units", day.paidUnits());
        values.put("first_in", iso(day.firstIn()));
        values.put("last_out", iso(day.lastOut()));
        values.put("late_minutes", day.lateMinutes());
        return values;
    }

    private static String iso(Instant value) {
        return value == null ? null : value.toString();
    }

    // Vết của một nhân viên trong [from, to] (gồm cả hai đầu), cũ trước mới sau.
    @Transactional(readOnly = true)
    public List<TimesheetChangeLog> history(UUID employeeId, LocalDate from, LocalDate to) {
        if (to.isBefore(from) || from.plusDays(MAX_RANGE_DAYS).isBefore(to)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Date range must be valid and at most %d days".formatted(MAX_RANGE_DAYS));
        }
        return repository.findByEmployeeIdAndWorkDateBetweenOrderByWorkDateAscCreatedAtAscIdAsc(employeeId, from, to);
    }

    private String json(Map<String, Object> values) {
        return values == null ? null : jsonMapper.writeValueAsString(values);
    }
}
