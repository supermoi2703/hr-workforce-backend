package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog.Action;
import com.hrmworkforce.backend.modules.timesheet.enums.PaidUnitsSource;
import com.hrmworkforce.backend.modules.timesheet.repository.TimesheetChangeLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.util.EnumSet;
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

    // Thêm một dòng vết. Chung giao dịch với thay đổi được ghi vết (MANDATORY): hoàn tác thì vết cũng không còn.
    @Transactional(propagation = Propagation.MANDATORY)
    public TimesheetChangeLog append(Entry e) {
        if (e.employeeId() == null || e.workDate() == null || e.action() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Employee, work date and action are required");
        }
        String reason = e.reason() == null || e.reason().isBlank() ? null : e.reason().strip();
        if (reason == null && REASON_REQUIRED.contains(e.action())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Reason is required for " + e.action());
        }
        if (reason != null && reason.length() > MAX_REASON_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Reason must be at most %d characters".formatted(MAX_REASON_LENGTH));
        }
        return repository.save(new TimesheetChangeLog(e.employeeId(), e.workDate(), e.officeId(), e.action(),
                e.actorUserId(), json(e.before()), json(e.after()), e.sourceBefore(), e.sourceAfter(), reason,
                e.refType(), e.refId(), clock.instant()));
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
