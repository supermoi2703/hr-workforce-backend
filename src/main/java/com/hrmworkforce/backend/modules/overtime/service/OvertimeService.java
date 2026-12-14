package com.hrmworkforce.backend.modules.overtime.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.dto.StepSpec;
import com.hrmworkforce.backend.modules.approval.dto.SubmitApproval;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalMode;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.enums.ApproverRule;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDay;
import com.hrmworkforce.backend.modules.leave.service.LeaveQueryService;
import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.service.NotificationParams;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.AssignRequest;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.ClaimRequest;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.OvertimeRequestResponse;
import com.hrmworkforce.backend.modules.overtime.entity.OvertimeRequest;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeCloseReason;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeKind;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeStatus;
import com.hrmworkforce.backend.modules.overtime.event.OvertimeChangedEvent;
import com.hrmworkforce.backend.modules.overtime.event.OvertimeNoticeEvent;
import com.hrmworkforce.backend.modules.overtime.repository.OvertimeRequestRepository;
import com.hrmworkforce.backend.modules.overtime.service.OvertimeRules.Window;
import com.hrmworkforce.backend.modules.project.dto.OvertimeTaskRef;
import com.hrmworkforce.backend.modules.project.service.ProjectQueryService;
import com.hrmworkforce.backend.modules.project.service.TaskQueryService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/*
 Hai luồng phiếu làm thêm giờ (ot-kpi.md mục 1.1, 1.2):
  - ASSIGNED: PM của dự án chứa task giao (không tự giao cho mình), khung phải còn ở tương lai -> WAIT_EMPLOYEE, báo
    nhân viên; nhân viên đồng ý (ACTIVE) / từ chối (REJECTED), báo PM đã giao; PM hủy trước giờ bắt đầu (CANCELLED,
    báo nhân viên); tới giờ bắt đầu chưa trả lời thì EXPIRED (OvertimeSettlementService.expire, job).
  - CLAIMED: nhân viên khai trước, hoặc sau tối đa overtime.claim_window_working_days ngày làm việc -> WAIT_APPROVAL,
    gửi module Phê duyệt một bước: PM của dự án (người khai là PM thì trưởng phòng). Nhân viên rút khi đang chờ.
 Mỗi lần tạo khóa advisory theo nhân viên để hai phiếu gửi cùng lúc không vượt trần / trùng khung.
 Đơn nghỉ cả ngày được duyệt hủy phiếu chờ / hiệu lực của ngày đó (cancelForLeave), báo nhân viên.
 Thông báo đi qua OvertimeNoticeEvent sau commit; mọi đổi trạng thái phát OvertimeChangedEvent.
 */
@Service
@RequiredArgsConstructor
public class OvertimeService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

    private final OvertimeRequestRepository repository;
    private final OvertimeRules rules;
    private final OvertimeViews views;
    private final OvertimeClaimDrafts drafts;
    private final TaskQueryService taskQueryService;
    private final ProjectQueryService projectQueryService;
    private final EmployeeQueryService employeeQueryService;
    private final LeaveQueryService leaveQueryService;
    private final TimesheetQueryService timesheetQueryService;
    private final ApprovalService approvalService;
    private final CurrentUserProvider currentUserProvider;
    private final ApplicationEventPublisher eventPublisher;
    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    // ===== ASSIGNED =====

    @Transactional
    public OvertimeRequestResponse assign(AssignRequest request) {
        UUID me = currentUserProvider.requireEmployeeId();
        if (me.equals(request.employeeId())) {
            throw new BusinessException(ErrorCode.OVERTIME_SELF_ASSIGN);
        }
        EmployeeSummary employee = employee(request.employeeId());
        OvertimeTaskRef task = taskQueryService.requireOvertimeTask(request.taskId(), employee.id(),
                request.workDate());
        if (!task.managerEmployeeIds().contains(me)) {
            throw new BusinessException(ErrorCode.OVERTIME_NOT_PROJECT_MANAGER);
        }
        timesheetQueryService.assertOfficeUnfrozen(employee.id(), request.workDate());
        lock(employee.id());
        Window window = rules.window(request.workDate(), request.startTime(), request.endTime(),
                timesheetQueryService.zoneOf(employee));
        if (!window.start().isAfter(clock.instant())) {
            throw new BusinessException(ErrorCode.OVERTIME_ASSIGN_TOO_LATE);
        }
        List<String> warnings = rules.check(employee, request.workDate(), window, null);
        OvertimeRequest r = newRequest(employee, task, request.workDate(), window, request.reason(), me,
                OvertimeKind.ASSIGNED, OvertimeStatus.WAIT_EMPLOYEE);
        EmployeeSummary assigner = employeeQueryService.findById(me).orElse(null);
        ZoneId zone = timesheetQueryService.zoneOf(employee);
        notice(NotificationType.OVERTIME_ASSIGNED, employee.id(), NotificationParams.of("requestId", r.getId(),
                "taskKey", r.getTaskKey(), "workDate", r.getWorkDate(),
                "startTime", HM.format(r.getStartAt().atZone(zone)), "endTime", HM.format(r.getEndAt().atZone(zone)),
                "assignerName", assigner == null ? null : assigner.fullName()));
        return views.one(r, warnings);
    }

    @Transactional
    public OvertimeRequestResponse accept(UUID id) {
        return respond(id, true, null);
    }

    @Transactional
    public OvertimeRequestResponse decline(UUID id, String reason) {
        return respond(id, false, reason);
    }

    private OvertimeRequestResponse respond(UUID id, boolean accepted, String note) {
        UUID me = currentUserProvider.requireEmployeeId();
        OvertimeRequest r = repository.findById(id).filter(x -> x.getEmployeeId().equals(me))
                .orElseThrow(() -> new BusinessException(ErrorCode.OVERTIME_NOT_FOUND));
        if (r.getStatus() != OvertimeStatus.WAIT_EMPLOYEE || !clock.instant().isBefore(r.getStartAt())) {
            throw new BusinessException(ErrorCode.OVERTIME_INVALID_STATE);
        }
        r.setStatus(accepted ? OvertimeStatus.ACTIVE : OvertimeStatus.REJECTED);
        r.setRespondedAt(clock.instant());
        r.setResponseNote(blankToNull(note));
        changed(r);
        EmployeeSummary employee = employeeQueryService.findById(me).orElse(null);
        notice(NotificationType.OVERTIME_RESPONDED, r.getRequestedByEmployeeId(), NotificationParams.of(
                "requestId", r.getId(), "employeeName", employee == null ? null : employee.fullName(),
                "taskKey", r.getTaskKey(), "workDate", r.getWorkDate(), "accepted", accepted),
                projectLink(r));
        return views.one(r, null);
    }

    /*
     Một nút hủy: PM hủy phiếu ASSIGNED chờ / hiệu lực trước giờ bắt đầu (báo nhân viên); nhân viên rút phiếu CLAIMED
     đang chờ duyệt (module Phê duyệt gọi lại OvertimeApprovalHandler.onWithdrawn).
     */
    @Transactional
    public OvertimeRequestResponse cancel(UUID id, String reason) {
        UUID me = currentUserProvider.requireEmployeeId();
        OvertimeRequest r = repository.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.OVERTIME_NOT_FOUND));
        if (r.getKind() == OvertimeKind.CLAIMED) {
            if (!me.equals(r.getEmployeeId())) {
                throw new BusinessException(ErrorCode.OVERTIME_NOT_FOUND);
            }
            if (r.getStatus() != OvertimeStatus.WAIT_APPROVAL) {
                throw new BusinessException(ErrorCode.OVERTIME_INVALID_STATE);
            }
            r.setCloseReason(OvertimeCloseReason.WITHDRAWN);
            r.setResponseNote(blankToNull(reason));
            approvalService.withdrawByModule(ApprovalType.OVERTIME, r.getId(), blankToNull(reason));
            return views.one(r, null);
        }
        if (!isManager(me, r)) {
            if (me.equals(r.getEmployeeId())) {
                throw new BusinessException(ErrorCode.OVERTIME_INVALID_STATE);
            }
            throw new BusinessException(ErrorCode.OVERTIME_NOT_FOUND);
        }
        boolean open = r.getStatus() == OvertimeStatus.WAIT_EMPLOYEE || r.getStatus() == OvertimeStatus.ACTIVE;
        if (!open || !clock.instant().isBefore(r.getStartAt())) {
            throw new BusinessException(ErrorCode.OVERTIME_INVALID_STATE);
        }
        r.setStatus(OvertimeStatus.CANCELLED);
        r.setCloseReason(OvertimeCloseReason.PM_CANCELLED);
        r.setResponseNote(blankToNull(reason));
        changed(r);
        notifyCancelled(r, "PM");
        return views.one(r, null);
    }

    // Phiếu được giao quá giờ bắt đầu mà chưa trả lời: EXPIRED, báo nhân viên (job gọi).
    @Transactional
    public boolean expire(UUID id) {
        OvertimeRequest r = repository.findById(id).orElse(null);
        if (r == null || r.getStatus() != OvertimeStatus.WAIT_EMPLOYEE || r.getStartAt().isAfter(clock.instant())) {
            return false;
        }
        r.setStatus(OvertimeStatus.EXPIRED);
        changed(r);
        notifyCancelled(r, "EXPIRED");
        return true;
    }

    // ===== CLAIMED =====

    @Transactional
    public OvertimeRequestResponse claim(ClaimRequest request) {
        UUID me = currentUserProvider.requireEmployeeId();
        EmployeeSummary employee = employee(me);
        LocalDate day = request.workDate();
        timesheetQueryService.assertOfficeUnfrozen(me, day);
        lock(me);
        OvertimeTaskRef task = taskQueryService.requireOvertimeTask(request.taskId(), me, day);
        if (today(employee).isAfter(drafts.deadline(employee, day))) {
            throw new BusinessException(ErrorCode.OVERTIME_CLAIM_WINDOW_CLOSED);
        }
        Window window = request.startTime() == null && request.endTime() == null
                ? drafts.suggestedWindow(employee, day)
                .orElseThrow(() -> new BusinessException(ErrorCode.OVERTIME_INVALID_WINDOW))
                : rules.window(day, request.startTime(), request.endTime(), timesheetQueryService.zoneOf(employee));
        List<String> warnings = rules.check(employee, day, window, null);
        OvertimeRequest r = newRequest(employee, task, day, window, request.reason(), me, OvertimeKind.CLAIMED,
                OvertimeStatus.WAIT_APPROVAL);
        List<UUID> managers = task.managerEmployeeIds().stream().filter(id -> !id.equals(me)).toList();
        StepSpec step = managers.isEmpty() || task.managerEmployeeIds().contains(me)
                ? StepSpec.of("Trưởng phòng", ApproverRule.DEPARTMENT_HEAD)
                : StepSpec.specific("PM dự án", ApprovalMode.ANY, managers);
        ZoneId zone = timesheetQueryService.zoneOf(employee);
        String title = "%s · Làm thêm giờ %s %s–%s · %s".formatted(employee.fullName(), day.format(DAY),
                HM.format(r.getStartAt().atZone(zone)), HM.format(r.getEndAt().atZone(zone)), task.key());
        ApprovalSummary approval = approvalService.submit(new SubmitApproval(ApprovalType.OVERTIME, r.getId(), title,
                r.getReason(), List.of(step), List.of()));
        r.setApprovalRequestId(approval.id());
        return views.one(r, warnings);
    }

    // ===== Đơn nghỉ cả ngày được duyệt =====

    // Hủy phiếu chờ / hiệu lực trong các ngày nghỉ cả ngày đã duyệt của [from, to]. Trả số phiếu bị hủy.
    @Transactional
    public int cancelForLeave(UUID employeeId, LocalDate from, LocalDate to) {
        Map<LocalDate, LeaveDay> leave = leaveQueryService.approvedLeaveDays(List.of(employeeId), from, to)
                .getOrDefault(employeeId, Map.of());
        int cancelled = 0;
        for (OvertimeRequest r : repository.findInRange(List.of(employeeId), from, to, EnumSet.of(
                OvertimeStatus.WAIT_EMPLOYEE, OvertimeStatus.WAIT_APPROVAL, OvertimeStatus.ACTIVE))) {
            LeaveDay day = leave.get(r.getWorkDate());
            if (day == null || !day.fullDay()) {
                continue;
            }
            r.setCloseReason(OvertimeCloseReason.LEAVE_APPROVED);
            if (r.getStatus() == OvertimeStatus.WAIT_APPROVAL) {
                approvalService.withdrawByModule(ApprovalType.OVERTIME, r.getId(), "Approved full-day leave");
            } else {
                r.setStatus(OvertimeStatus.CANCELLED);
                changed(r);
            }
            notifyCancelled(r, "LEAVE");
            cancelled++;
        }
        return cancelled;
    }

    // ===== tiện ích =====

    private OvertimeRequest newRequest(EmployeeSummary employee, OvertimeTaskRef task, LocalDate day, Window window,
                                       String reason, UUID requestedBy, OvertimeKind kind, OvertimeStatus status) {
        OvertimeRequest r = new OvertimeRequest();
        r.setEmployeeId(employee.id());
        r.setProjectId(task.projectId());
        r.setTaskId(task.taskId());
        r.setTaskKey(task.key());
        r.setTaskTitle(task.title() == null || task.title().length() <= 300 ? task.title()
                : task.title().substring(0, 300));
        r.setWorkDate(day);
        // biết ngay lúc tạo, FE hiện nhãn ngày nghỉ/lễ trước khi tính giờ
        r.setDayType(timesheetQueryService.scheduleOn(employee, day).dayType());
        r.setStartAt(window.start());
        r.setEndAt(window.end());
        r.setKind(kind);
        r.setStatus(status);
        r.setReason(blankToNull(reason));
        r.setRequestedByEmployeeId(requestedBy);
        r = repository.saveAndFlush(r);
        changed(r);
        return r;
    }

    void notifyCancelled(OvertimeRequest r, String cause) {
        notice(NotificationType.OVERTIME_CANCELLED, r.getEmployeeId(), NotificationParams.of("requestId", r.getId(),
                "taskKey", r.getTaskKey(), "workDate", r.getWorkDate(), "cause", cause));
    }

    // Trang dự án của FE đi theo mã dự án.
    private String projectLink(OvertimeRequest r) {
        return r.getProjectId() == null ? "/overtime" : projectQueryService.find(r.getProjectId())
                .map(p -> "/projects/" + p.code() + "?tab=overtime").orElse("/overtime");
    }

    private boolean isManager(UUID me, OvertimeRequest r) {
        if (me.equals(r.getRequestedByEmployeeId())) {
            return true;
        }
        return r.getProjectId() != null && projectQueryService.projectManagerOn(r.getProjectId(), LocalDate.now(clock))
                .filter(me::equals).isPresent();
    }

    private void changed(OvertimeRequest r) {
        eventPublisher.publishEvent(new OvertimeChangedEvent(r.getId(), r.getEmployeeId(), r.getWorkDate(),
                r.getStatus()));
    }

    private void notice(NotificationType type, UUID employeeId, Map<String, Object> params) {
        notice(type, employeeId, params, "/overtime");
    }

    private void notice(NotificationType type, UUID employeeId, Map<String, Object> params, String link) {
        if (employeeId != null) {
            eventPublisher.publishEvent(new OvertimeNoticeEvent(type, List.of(employeeId), params, link));
        }
    }

    private void lock(UUID employeeId) {
        jdbcTemplate.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null,
                "overtime:" + employeeId);
    }

    private EmployeeSummary employee(UUID id) {
        return employeeQueryService.findById(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.EMPLOYEE_NOT_FOUND));
    }

    private LocalDate today(EmployeeSummary employee) {
        return LocalDate.now(clock.withZone(timesheetQueryService.zoneOf(employee)));
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
