package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalHandler;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalOutcome;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.timesheet.entity.AttendanceExplanation;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog.Action;
import com.hrmworkforce.backend.modules.timesheet.enums.ExplanationStatus;
import com.hrmworkforce.backend.modules.timesheet.enums.PaidUnitsSource;
import com.hrmworkforce.backend.modules.timesheet.repository.AttendanceExplanationRepository;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetChangeLogService.Entry;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/*
 Áp kết quả duyệt giải trình công loại ATTENDANCE_EXPLANATION (một bước DIRECT_MANAGER) vào bảng công. Chạy trong
 giao dịch của lần duyệt / từ chối / rút (xem ApprovalHandler). Các hàm approve / reject / withdraw nhận entity đã
 khóa (lockAndLoad) và cũng được AttendanceExplanationService dùng cho đường HR (ngày MISSING_OUT, không qua
 ApprovalService), nên toàn bộ việc đổi trạng thái giải trình + tính lại + ghi vết nằm ở một chỗ.
 Duyệt: đổi sang APPROVED (dòng APPROVED cũ của ngày bị thay: is_current = false, superseded_by), flush rồi
 TimesheetService.recompute dưới khóa nhân viên, ghi vết EXPLAIN_APPROVED. Từ chối / rút: chỉ đổi trạng thái và
 ghi vết, không đổi công.
 */
@Component
@RequiredArgsConstructor
public class AttendanceExplanationApprovalHandler implements ApprovalHandler {

    static final String REF_TYPE = "ATTENDANCE_EXPLANATION";
    static final String APPLIED_RECOMPUTED = "RECOMPUTED";
    static final String APPLIED_ADJUST_NEXT_PERIOD = "ADJUST_NEXT_PERIOD";

    private static final String DAY_STATE = """
            select status, paid_units, paid_units_source, first_in, last_out, late_minutes
            from timesheet_days where employee_id = ? and work_date = ?
            """;

    private final AttendanceExplanationRepository repository;
    private final TimesheetService timesheetService;
    private final TimesheetPeriodGuard periodGuard;
    private final TimesheetLateChangeService lateChangeService;
    private final TimesheetChangeLogService changeLogService;
    private final EmployeeQueryService employeeQueryService;
    private final JdbcTemplate jdbcTemplate;
    private final EntityManager entityManager;

    // Ảnh chụp một dòng timesheet_days để ghi vết trước / sau.
    public record DaySnapshot(String status, BigDecimal paidUnits, PaidUnitsSource source, Instant firstIn,
                              Instant lastOut, int lateMinutes) {

        public Map<String, Object> toMap() {
            Map<String, Object> values = new LinkedHashMap<>();
            values.put("status", status);
            values.put("paid_units", paidUnits);
            values.put("first_in", firstIn == null ? null : firstIn.toString());
            values.put("last_out", lastOut == null ? null : lastOut.toString());
            values.put("late_minutes", lateMinutes);
            return values;
        }
    }

    @Override
    public ApprovalType type() {
        return ApprovalType.ATTENDANCE_EXPLANATION;
    }

    @Override
    public void onApproved(ApprovalOutcome outcome) {
        approve(lockAndLoad(outcome.refId()), outcome.decidedByUserId(), outcome.comment());
    }

    @Override
    public void onRejected(ApprovalOutcome outcome) {
        reject(lockAndLoad(outcome.refId()), outcome.decidedByUserId(), outcome.comment());
    }

    @Override
    public void onWithdrawn(ApprovalOutcome outcome) {
        withdraw(lockAndLoad(outcome.refId()), outcome.decidedByUserId(), outcome.comment());
    }

    /*
     Lấy khóa advisory của nhân viên rồi đọc lại giải trình (refresh) để thấy kết quả của người xử lý trước.
     Phải gọi trong giao dịch.
     */
    public AttendanceExplanation lockAndLoad(UUID explanationId) {
        UUID employeeId = repository.findEmployeeIdById(explanationId)
                .orElseThrow(() -> new IllegalStateException("Explanation not found: " + explanationId));
        timesheetService.lockEmployee(employeeId);
        AttendanceExplanation explanation = repository.findById(explanationId)
                .orElseThrow(() -> new IllegalStateException("Explanation not found: " + explanationId));
        entityManager.refresh(explanation);
        return explanation;
    }

    public void approve(AttendanceExplanation e, UUID actorUserId, String note) {
        requirePending(e);
        DaySnapshot before = snapshot(e.getEmployeeId(), e.getWorkDate());
        for (AttendanceExplanation old : repository.findByEmployeeIdAndWorkDateAndStatusAndCurrentTrue(
                e.getEmployeeId(), e.getWorkDate(), ExplanationStatus.APPROVED)) {
            old.setCurrent(false);
            old.setSupersededBy(e.getId());
        }
        e.setStatus(ExplanationStatus.APPROVED);
        // Kỳ chứa ngày đã LOCKED (duyệt sau chốt, TS-48): không sửa bảng công, ghi cờ cho lương tạo ADJUST kỳ sau.
        // Giữ for share dòng kỳ tới hết giao dịch nên kỳ không thể đổi trạng thái giữa chừng.
        if (periodGuard.isLocked(e.getWorkDate())) {
            e.setAppliedAs(APPLIED_ADJUST_NEXT_PERIOD);
            repository.flush();
            lateChangeService.record(e.getEmployeeId(), e.getWorkDate(),
                    com.hrmworkforce.backend.modules.timesheet.enums.LateChangeSource.EXPLANATION_APPROVED, REF_TYPE,
                    e.getId(), lateChangeService.proposedUnits(e.getEmployeeId(), e.getWorkDate(), e.getClaimedIn(),
                            e.getClaimedOut()), "Explanation approved after the period was locked", actorUserId);
            log(e, Action.ADJUST_NEXT_PERIOD, actorUserId, before, before,
                    note == null || note.isBlank() ? "Approved after the period was locked" : note);
            return;
        }
        e.setAppliedAs(APPLIED_RECOMPUTED);
        // DayOverrideSource đọc bằng JDBC nên phải đẩy thay đổi xuống DB trước khi tính lại.
        repository.flush();
        timesheetService.recompute(e.getEmployeeId(), e.getWorkDate());
        DaySnapshot after = snapshot(e.getEmployeeId(), e.getWorkDate());
        log(e, Action.EXPLAIN_APPROVED, actorUserId, before, after, note);
    }

    public void reject(AttendanceExplanation e, UUID actorUserId, String reason) {
        requirePending(e);
        e.setStatus(ExplanationStatus.REJECTED);
        repository.flush();
        DaySnapshot same = snapshot(e.getEmployeeId(), e.getWorkDate());
        log(e, Action.EXPLAIN_REJECTED, actorUserId, same, same, reason);
    }

    public void withdraw(AttendanceExplanation e, UUID actorUserId, String reason) {
        requirePending(e);
        e.setStatus(ExplanationStatus.WITHDRAWN);
        repository.flush();
        DaySnapshot same = snapshot(e.getEmployeeId(), e.getWorkDate());
        log(e, Action.EXPLAIN_WITHDRAWN, actorUserId, same, same, reason);
    }

    // Dòng ngày công hiện có (null nếu chưa từng được tính).
    public DaySnapshot snapshot(UUID employeeId, LocalDate day) {
        List<DaySnapshot> rows = jdbcTemplate.query(DAY_STATE, (rs, n) -> new DaySnapshot(rs.getString("status"),
                rs.getBigDecimal("paid_units"), PaidUnitsSource.valueOf(rs.getString("paid_units_source")),
                instant(rs.getObject("first_in", OffsetDateTime.class)),
                instant(rs.getObject("last_out", OffsetDateTime.class)), rs.getInt("late_minutes")),
                employeeId, day);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static void requirePending(AttendanceExplanation e) {
        if (e.getStatus() != ExplanationStatus.PENDING) {
            throw new BusinessException(ErrorCode.CONFLICT, "This explanation has already been decided");
        }
    }

    private void log(AttendanceExplanation e, Action action, UUID actor, DaySnapshot before, DaySnapshot after,
                     String reason) {
        UUID officeId = employeeQueryService.findById(e.getEmployeeId()).map(s -> s.officeId()).orElse(null);
        changeLogService.append(new Entry(e.getEmployeeId(), e.getWorkDate(), officeId, action, actor,
                before == null ? null : before.toMap(), after == null ? null : after.toMap(),
                before == null ? null : before.source(), after == null ? null : after.source(), reason, REF_TYPE,
                e.getId()));
    }

    private static Instant instant(OffsetDateTime value) {
        return value == null ? null : value.toInstant();
    }
}
