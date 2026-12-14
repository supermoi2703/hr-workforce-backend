package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.approval.dto.StepSpec;
import com.hrmworkforce.backend.modules.approval.dto.SubmitApproval;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.enums.ApproverRule;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceExplanationDtos.ExplanationResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceExplanationDtos.SubmitRequest;
import com.hrmworkforce.backend.modules.timesheet.entity.AttendanceExplanation;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog;
import com.hrmworkforce.backend.modules.timesheet.entity.TimesheetChangeLog.Action;
import com.hrmworkforce.backend.modules.timesheet.enums.ExplanationStatus;
import com.hrmworkforce.backend.modules.timesheet.repository.AttendanceExplanationRepository;
import com.hrmworkforce.backend.modules.timesheet.repository.TimesheetChangeLogRepository;
import com.hrmworkforce.backend.modules.timesheet.service.AttendanceExplanationApprovalHandler.DaySnapshot;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetChangeLogService.Entry;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/*
 Giải trình công của nhân viên (TS-33, TS-34, TS-35, TS-37, TS-39, TS-42, TS-64; KG-01..KG-23). Luồng gửi, cùng một
 giao dịch: kiểm đầu vào -> ngày đã qua và trong 7 ngày dương lịch (múi giờ văn phòng) -> khóa advisory theo nhân viên
 -> tính lại ngày để có trạng thái thật -> kiểm loại ngày, chưa có quyết định HR, chưa có đơn chờ -> lưu PENDING ->
 phân luồng theo trạng thái ngày:
  MISSING_OUT: đường HR, không tạo yêu cầu ở ApprovalService (approval_request_id null), HR có attendance:manage
               duyệt / từ chối; HR không xử lý đơn của chính mình, hai HR cùng xử lý thì người sau nhận 409;
  loại khác:   một yêu cầu ATTENDANCE_EXPLANATION một bước DIRECT_MANAGER; duyệt / từ chối / rút đi qua
               AttendanceExplanationApprovalHandler.
 Duyệt (cả hai đường) thì giải trình thành nguồn EXPLANATION, recompute ngày đó dưới khóa nhân viên cùng giao dịch,
 ghi vết; từ chối / hủy không đổi công. Quyết định HR (FULL / HALF / ZERO) vẫn thắng giải trình (Q9, TS-61).
 Giả định: ngày hợp lệ để giải trình là ABSENT, MISSING_OUT, LATE, EARLY, LATE_EARLY (đặc tả TS-34 không nói các ngày
 khác nên bị từ chối); ngày đã có quyết định HR hiện hành thì từ chối (409); sau từ chối / hủy được gửi lại nếu còn
 hạn; hạn 7 ngày là hằng số trong code (chưa là tham số cấu hình); gửi mới khi kỳ đã LOCKED thì 409 PERIOD_LOCKED. Lý do từ chối ở đường HR nằm trong vết (EXPLAIN_REJECTED),
 không có cột riêng.
 */
@Service
@RequiredArgsConstructor
public class AttendanceExplanationService {

    static final int WINDOW_DAYS = 7;
    static final String MANAGE_PERMISSION = "attendance:manage";
    static final int MAX_REASON_LENGTH = 1000;
    private static final Set<String> ELIGIBLE = Set.of("ABSENT", "MISSING_OUT", "LATE", "EARLY", "LATE_EARLY");
    private static final Set<Action> DECISION_ACTIONS = EnumSet.of(Action.EXPLAIN_APPROVED, Action.EXPLAIN_REJECTED,
            Action.EXPLAIN_WITHDRAWN);

    private final AttendanceExplanationRepository repository;
    private final AttendanceExplanationApprovalHandler handler;
    private final TimesheetChangeLogRepository changeLogRepository;
    private final TimesheetChangeLogService changeLogService;
    private final TimesheetService timesheetService;
    private final TimesheetPeriodGuard periodGuard;
    private final WorkScheduleService workScheduleService;
    private final EmployeeQueryService employeeQueryService;
    private final ApprovalService approvalService;
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final JdbcTemplate jdbcTemplate;

    // Nhân viên gửi giải trình cho ngày của chính mình.
    @Transactional
    public ExplanationResponse submit(SubmitRequest cmd) {
        if (cmd == null || cmd.workDate() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Work date is required");
        }
        String reason = cmd.reason() == null ? "" : cmd.reason().strip();
        if (reason.isEmpty()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Reason is required");
        }
        if (reason.length() > MAX_REASON_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Reason must be at most %d characters".formatted(MAX_REASON_LENGTH));
        }
        if (cmd.claimedIn() == null && cmd.claimedOut() == null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Claimed check-in or check-out time is required");
        }
        if (cmd.claimedIn() != null && cmd.claimedOut() != null && !cmd.claimedOut().isAfter(cmd.claimedIn())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Claimed check-out must be after check-in");
        }
        UUID employeeId = currentUserProvider.requireEmployeeId();
        EmployeeSummary employee = employeeQueryService.findById(employeeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Employee not found"));
        LocalDate day = cmd.workDate();
        periodGuard.assertNotFrozen(employeeId, day, day);
        LocalDate today = workScheduleService.today(employee);
        if (!day.isBefore(today)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Only a past day can be explained");
        }
        if (ChronoUnit.DAYS.between(day, today) > WINDOW_DAYS) {
            throw new BusinessException(ErrorCode.EXPLANATION_EXPIRED);
        }
        ZoneId zone = workScheduleService.zoneOf(employee);
        requireOnDay(cmd.claimedIn(), day, zone);
        requireOnDay(cmd.claimedOut(), day, zone);
        if (cmd.attachmentFileId() != null && !ownsActiveFile(cmd.attachmentFileId())) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Attachment file is not available");
        }

        // Khóa kỳ trước, khóa nhân viên sau; kỳ đã LOCKED thì 409 PERIOD_LOCKED (G4), HR dùng late-changes.
        periodGuard.assertPeriodsOpen(day, day);
        timesheetService.lockEmployee(employeeId);
        timesheetService.recompute(employeeId, day);
        DaySnapshot before = handler.snapshot(employeeId, day);
        if (before == null || !ELIGIBLE.contains(before.status())) {
            throw new BusinessException(ErrorCode.EXPLANATION_DAY_NOT_ELIGIBLE,
                    "This day cannot be explained (status: %s)".formatted(before == null ? "none" : before.status()));
        }
        if (hasCurrentDecision(employeeId, day)) {
            throw new BusinessException(ErrorCode.CONFLICT, "HR has already decided this day");
        }
        if (repository.findFirstByEmployeeIdAndWorkDateAndStatus(employeeId, day, ExplanationStatus.PENDING)
                .isPresent()) {
            throw new BusinessException(ErrorCode.EXPLANATION_PENDING);
        }

        AttendanceExplanation e = new AttendanceExplanation();
        e.setEmployeeId(employeeId);
        e.setWorkDate(day);
        e.setClaimedIn(cmd.claimedIn());
        e.setClaimedOut(cmd.claimedOut());
        e.setReason(reason);
        e.setAttachmentFileId(cmd.attachmentFileId());
        e.setStatus(ExplanationStatus.PENDING);
        e = repository.save(e);
        if (!"MISSING_OUT".equals(before.status())) {
            UUID requestId = approvalService.submit(new SubmitApproval(ApprovalType.ATTENDANCE_EXPLANATION, e.getId(),
                    employee.fullName() + " · Giải trình công ngày " + day, reason,
                    List.of(StepSpec.of("Quản lý trực tiếp", ApproverRule.DIRECT_MANAGER)), List.of())).id();
            e.setApprovalRequestId(requestId);
        }
        repository.flush();
        changeLogService.append(new Entry(employeeId, day, employee.officeId(), Action.EXPLAIN_SUBMIT,
                currentUserProvider.userId(), before.toMap(), before.toMap(), before.source(), before.source(), reason,
                AttendanceExplanationApprovalHandler.REF_TYPE, e.getId()));
        return toResponse(e, null);
    }

    // Nhân viên hủy giải trình của mình khi còn chờ.
    @Transactional
    public ExplanationResponse cancel(UUID id, String reason) {
        UUID employeeId = currentUserProvider.requireEmployeeId();
        AttendanceExplanation e = repository.findById(id).filter(x -> x.getEmployeeId().equals(employeeId))
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Explanation not found"));
        if (e.getStatus() != ExplanationStatus.PENDING) {
            throw new BusinessException(ErrorCode.APPROVAL_NOT_PENDING);
        }
        if (e.getApprovalRequestId() != null) {
            // Đi qua ApprovalService; handler lấy khóa nhân viên sau khi ApprovalService khóa yêu cầu (cùng thứ tự với duyệt).
            approvalService.withdrawByModule(ApprovalType.ATTENDANCE_EXPLANATION, id, reason);
        } else {
            handler.withdraw(handler.lockAndLoad(id), currentUserProvider.userId(), reason);
        }
        return toResponse(repository.findById(id).orElseThrow(), null);
    }

    // Giải trình của tôi, mới nhất trước.
    @Transactional(readOnly = true)
    public List<ExplanationResponse> mine() {
        UUID employeeId = currentUserProvider.requireEmployeeId();
        return repository.findTop50ByEmployeeIdOrderByCreatedAtDescIdDesc(employeeId).stream()
                .map(e -> toResponse(e, null)).toList();
    }

    // Hàng chờ HR: giải trình ngày MISSING_OUT còn PENDING, trong phạm vi dữ liệu của người gọi.
    @Transactional(readOnly = true)
    public List<ExplanationResponse> hrQueue() {
        requirePermission();
        Optional<Set<UUID>> visible = dataScopeService.visibleEmployeeIds(MANAGE_PERMISSION);
        List<AttendanceExplanation> rows;
        if (visible.isEmpty()) {
            rows = repository.findTop500ByStatusAndApprovalRequestIdIsNullOrderByWorkDateAscCreatedAtAscIdAsc(
                    ExplanationStatus.PENDING);
        } else if (visible.get().isEmpty()) {
            return List.of();
        } else {
            rows = repository
                    .findTop500ByStatusAndApprovalRequestIdIsNullAndEmployeeIdInOrderByWorkDateAscCreatedAtAscIdAsc(
                            ExplanationStatus.PENDING, visible.get());
        }
        Map<UUID, String> names = employeeQueryService
                .findByIds(rows.stream().map(AttendanceExplanation::getEmployeeId).distinct().toList()).stream()
                .collect(Collectors.toMap(EmployeeSummary::id, s -> s.fullName() == null ? "" : s.fullName(),
                        (a, b) -> a));
        return rows.stream().map(e -> toResponse(e, names.get(e.getEmployeeId()))).toList();
    }

    // HR duyệt giải trình ngày MISSING_OUT: giờ khai thành nguồn EXPLANATION rồi tính lại ngày.
    @Transactional
    public ExplanationResponse hrApprove(UUID id, String reason) {
        AttendanceExplanation e = hrLoad(id, reason);
        periodGuard.assertNotFrozen(e.getEmployeeId(), e.getWorkDate(), e.getWorkDate());
        if (hasCurrentDecision(e.getEmployeeId(), e.getWorkDate())) {
            throw new BusinessException(ErrorCode.CONFLICT,
                    "HR has already decided this day, change that decision instead");
        }
        handler.approve(e, currentUserProvider.userId(), reason.strip());
        return toResponse(e, null);
    }

    // HR từ chối giải trình ngày MISSING_OUT: ngày công không đổi (vẫn chờ HR quyết đủ / nửa / 0).
    @Transactional
    public ExplanationResponse hrReject(UUID id, String reason) {
        AttendanceExplanation e = hrLoad(id, reason);
        handler.reject(e, currentUserProvider.userId(), reason.strip());
        return toResponse(e, null);
    }

    /*
     Kiểm lý do, quyền, đường HR, công tâm (TS-37), phạm vi (TS-43), rồi khóa nhân viên và đọc lại: người đến sau
     thấy đơn đã xử lý (409 từ requirePending).
     */
    private AttendanceExplanation hrLoad(UUID id, String reason) {
        if (reason == null || reason.isBlank()) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Reason is required");
        }
        if (reason.strip().length() > MAX_REASON_LENGTH) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "Reason must be at most %d characters".formatted(MAX_REASON_LENGTH));
        }
        requirePermission();
        UUID employeeId = repository.findEmployeeIdById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Explanation not found"));
        if (currentUserProvider.employeeId().filter(employeeId::equals).isPresent()) {
            throw new BusinessException(ErrorCode.FORBIDDEN, "You cannot decide your own explanation");
        }
        dataScopeService.requireAccess(MANAGE_PERMISSION, employeeId);
        AttendanceExplanation e = handler.lockAndLoad(id);
        if (e.getApprovalRequestId() != null) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "This explanation is decided by the direct manager through the approval inbox");
        }
        if (e.getStatus() != ExplanationStatus.PENDING) {
            throw new BusinessException(ErrorCode.CONFLICT, "This explanation has already been decided");
        }
        return e;
    }

    private void requirePermission() {
        if (!currentUserProvider.hasPermission(MANAGE_PERMISSION)) {
            currentUserProvider.require();
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    private static void requireOnDay(Instant time, LocalDate day, ZoneId zone) {
        if (time != null && !time.atZone(zone).toLocalDate().equals(day)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Claimed time must fall on the explained day");
        }
    }

    private boolean ownsActiveFile(UUID fileId) {
        Integer n = jdbcTemplate.queryForObject(
                "select count(*) from stored_files where id = ? and status = 'ACTIVE' and owner_user_id = ?",
                Integer.class, fileId, currentUserProvider.userId());
        return n != null && n > 0;
    }

    private boolean hasCurrentDecision(UUID employeeId, LocalDate day) {
        Integer n = jdbcTemplate.queryForObject("""
                select count(*) from timesheet_day_decisions
                where employee_id = ? and work_date = ? and is_current and superseded_by is null
                """, Integer.class, employeeId, day);
        return n != null && n > 0;
    }

    private ExplanationResponse toResponse(AttendanceExplanation e, String employeeName) {
        String note = null;
        if (e.getStatus() != ExplanationStatus.PENDING && e.getId() != null) {
            note = changeLogRepository.findFirstByRefTypeAndRefIdAndActionInOrderByCreatedAtDescIdDesc(
                    AttendanceExplanationApprovalHandler.REF_TYPE, e.getId(), DECISION_ACTIONS)
                    .map(TimesheetChangeLog::getReason).orElse(null);
        }
        return ExplanationResponse.of(e, employeeName, note);
    }
}
