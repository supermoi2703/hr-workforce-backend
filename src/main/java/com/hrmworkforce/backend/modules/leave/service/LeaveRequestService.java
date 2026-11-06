package com.hrmworkforce.backend.modules.leave.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.approval.dto.StepSpec;
import com.hrmworkforce.backend.modules.approval.dto.SubmitApproval;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.enums.ApproverRule;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.calendar.service.OfficeCalendarService;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveBalanceResponse;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDraft;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeavePreview;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveRequestCreate;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveRequestDetail;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveRequestResponse;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveTypeResponse;
import com.hrmworkforce.backend.modules.leave.entity.LeaveRequest;
import com.hrmworkforce.backend.modules.leave.entity.LeaveType;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.leave.enums.LeaveRequestStatus;
import com.hrmworkforce.backend.modules.leave.repository.LeaveRequestRepository;
import com.hrmworkforce.backend.modules.leave.repository.LeaveTypeRepository;
import com.hrmworkforce.backend.modules.leave.repository.RemoteWorkRequestRepository;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/*
 Đơn nghỉ (docs/policies/leave.md mục 3–6). Kiểm tra khi gửi, theo thứ tự:
  1. loại nghỉ tồn tại; ngày hợp lệ (nửa ngày chỉ cho đơn một ngày; không dài quá leave.max_request_days);
  2. ngày đã qua: chỉ loại được gửi sau (nghỉ ốm), lùi tối đa leave.backdate_max_days;
  3. có ít nhất một ngày làm việc (bỏ thứ Bảy, Chủ nhật, ngày lễ của văn phòng); không quá số ngày tối đa của loại;
  4. không trùng buổi với đơn nghỉ / đơn WFH đang chờ hoặc đã duyệt;
  5. phép năm: đủ số dư (đã trừ phần đang tạm giữ).
 Gửi muộn hơn leave.min_notice_days (loại cần báo trước) vẫn gửi được nhưng đơn bị đánh dấu "gấp" để người duyệt thấy.
 Người duyệt: quản lý trực tiếp; đơn từ approval.leave_hr_step_min_days ngày thêm bước HR văn phòng.
 */
@Service
@RequiredArgsConstructor
public class LeaveRequestService {

    static final String MIN_NOTICE_DAYS = "leave.min_notice_days";
    static final String BACKDATE_MAX_DAYS = "leave.backdate_max_days";
    static final String MAX_REQUEST_DAYS = "leave.max_request_days";
    static final String HR_STEP_MIN_DAYS = "approval.leave_hr_step_min_days";
    static final ZoneId DEFAULT_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private static final BigDecimal HALF = new BigDecimal("0.5");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final LeaveRequestRepository requestRepository;
    private final LeaveTypeRepository typeRepository;
    private final RemoteWorkRequestRepository remoteWorkRepository;
    private final LeaveBalanceService balanceService;
    private final OfficeCalendarService officeCalendarService;
    private final EmployeeQueryService employeeQueryService;
    private final ApprovalService approvalService;
    private final DataScopeService dataScopeService;
    private final PolicySettings policySettings;
    private final CurrentUserProvider currentUserProvider;
    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    @Transactional(readOnly = true)
    public List<LeaveTypeResponse> types() {
        return typeRepository.findByActiveTrueOrderBySortOrder().stream().map(LeaveTypeResponse::of).toList();
    }

    // Xem trước đơn (không lưu): giao diện dùng để hiện số ngày, cảnh báo gấp, số dư sau khi nghỉ.
    @Transactional
    public LeavePreview preview(LeaveDraft draft) {
        return evaluate(currentEmployee(), draft).preview();
    }

    @Transactional
    public LeaveRequestResponse submit(LeaveRequestCreate command) {
        EmployeeSummary employee = currentEmployee();
        // Khóa theo nhân viên: hai lần bấm gửi gần như cùng lúc không tạo hai đơn trùng ngày.
        jdbcTemplate.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null,
                "leave:" + employee.id());
        Evaluation ev = evaluate(employee, command.draft());
        if (ev.problem() != null) {
            throw new BusinessException(ev.problem());
        }

        LeaveRequest request = new LeaveRequest();
        request.setEmployeeId(employee.id());
        request.setLeaveTypeCode(ev.type().getCode());
        request.setStartDate(command.startDate());
        request.setEndDate(command.endDate());
        request.setPart(command.part());
        request.setDays(ev.days());
        request.setReason(command.reason().strip());
        request.setShortNotice(ev.shortNotice());
        request.setStatus(LeaveRequestStatus.PENDING);
        request = requestRepository.save(request);
        if (ev.type().isDeductsBalance()) {
            balanceService.hold(request);
        }

        List<StepSpec> steps = new ArrayList<>(List.of(StepSpec.of("Quản lý trực tiếp", ApproverRule.DIRECT_MANAGER)));
        if (ev.needsHrStep()) {
            steps.add(StepSpec.of("HR văn phòng", ApproverRule.OFFICE_HR));
        }
        approvalService.submit(new SubmitApproval(ApprovalType.LEAVE, request.getId(),
                title(employee, ev.type(), request, request.isShortNotice()), request.getReason(), steps, List.of()));
        return response(request, employee);
    }

    @Transactional(readOnly = true)
    public List<LeaveRequestResponse> mine() {
        EmployeeSummary employee = currentEmployee();
        return requestRepository.findTop50ByEmployeeIdOrderByStartDateDesc(employee.id()).stream()
                .map(r -> response(r, employee)).toList();
    }

    // Người tạo, hoặc người thấy được bảng công của người đó (quản lý, HR) xem được đơn.
    @Transactional(readOnly = true)
    public LeaveRequestDetail detail(UUID id) {
        LeaveRequest request = requestRepository.findById(id)
                .filter(r -> isMine(r) || dataScopeService.canAccessEmployee(PermissionCodes.ATTENDANCE_READ,
                        r.getEmployeeId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Leave request not found"));
        EmployeeSummary employee = employeeQueryService.findById(request.getEmployeeId()).orElse(null);
        return new LeaveRequestDetail(response(request, employee),
                approvalService.findActiveOrLatest(ApprovalType.LEAVE, id).orElse(null),
                approvalService.findActiveOrLatest(ApprovalType.LEAVE_CANCEL, id).orElse(null));
    }

    // Rút đơn đang chờ duyệt, hoặc rút yêu cầu hủy đang chờ. Handler cập nhật trạng thái và trả phép tạm giữ.
    @Transactional
    public LeaveRequestResponse withdraw(UUID id, String reason) {
        LeaveRequest request = ownRequest(id);
        if (request.getStatus() == LeaveRequestStatus.PENDING) {
            approvalService.withdrawByModule(ApprovalType.LEAVE, id, reason);
        } else if (request.getCancelStatus() == ApprovalStatus.PENDING) {
            approvalService.withdrawByModule(ApprovalType.LEAVE_CANCEL, id, reason);
        } else {
            throw new BusinessException(ErrorCode.APPROVAL_NOT_PENDING);
        }
        return response(request, currentEmployee());
    }

    // Xin hủy đơn đã duyệt: một yêu cầu duyệt mới (LEAVE_CANCEL), quản lý trực tiếp duyệt (leave.md mục 6).
    @Transactional
    public LeaveRequestResponse cancel(UUID id, String reason) {
        LeaveRequest request = ownRequest(id);
        if (request.getStatus() != LeaveRequestStatus.APPROVED || request.getCancelStatus() == ApprovalStatus.PENDING) {
            throw new BusinessException(ErrorCode.LEAVE_NOT_CANCELLABLE);
        }
        EmployeeSummary employee = currentEmployee();
        LeaveType type = typeRepository.findById(request.getLeaveTypeCode()).orElseThrow();
        request.setCancelStatus(ApprovalStatus.PENDING);
        request.setCancelReason(reason.strip());
        approvalService.submit(new SubmitApproval(ApprovalType.LEAVE_CANCEL, request.getId(),
                "Hủy đơn · " + title(employee, type, request, false), request.getCancelReason(),
                List.of(StepSpec.of("Quản lý trực tiếp", ApproverRule.DIRECT_MANAGER)), List.of()));
        return response(request, employee);
    }

    @Transactional
    public LeaveBalanceResponse myBalance(Integer year) {
        EmployeeSummary employee = currentEmployee();
        LocalDate today = today(employee);
        balanceService.ensureAccrued(employee, today);
        return balanceService.balanceOf(employee, year != null ? year : today.getYear());
    }

    // ===== Kiểm tra =====

    record Evaluation(LeaveDraft draft, LeaveType type, BigDecimal days, List<LocalDate> workingDays,
                      boolean shortNotice, int minNoticeDays, LocalDate onTimeDeadline, boolean backdated,
                      boolean needsHrStep, BigDecimal balanceAvailable, ErrorCode problem) {

        LeavePreview preview() {
            BigDecimal after = balanceAvailable == null ? null : balanceAvailable.subtract(days);
            return new LeavePreview(draft.leaveType(), draft.startDate(), draft.endDate(), draft.part(), days,
                    workingDays, shortNotice, minNoticeDays, onTimeDeadline, backdated, needsHrStep,
                    balanceAvailable, after, problem == null ? null : problem.getCode());
        }
    }

    Evaluation evaluate(EmployeeSummary employee, LeaveDraft draft) {
        LocalDate today = today(employee);
        LocalDate start = draft.startDate();
        LocalDate end = draft.endDate();
        int minNotice = policySettings.getInt(MIN_NOTICE_DAYS, employee.officeId(), today);
        LeaveType type = typeRepository.findById(draft.leaveType().strip()).filter(LeaveType::isActive).orElse(null);
        if (type == null) {
            return problem(draft, null, minNotice, ErrorCode.LEAVE_TYPE_NOT_FOUND);
        }
        int maxRequestDays = policySettings.getInt(MAX_REQUEST_DAYS, employee.officeId(), today);
        if (end.isBefore(start) || (draft.part() != LeavePart.FULL_DAY && !start.equals(end))
                || ChronoUnit.DAYS.between(start, end) + 1 > maxRequestDays) {
            return problem(draft, type, minNotice, ErrorCode.LEAVE_INVALID_RANGE);
        }
        boolean backdated = start.isBefore(today);
        if (backdated && (!type.isBackdateAllowed() || start.isBefore(
                today.minusDays(policySettings.getInt(BACKDATE_MAX_DAYS, employee.officeId(), today))))) {
            return problem(draft, type, minNotice, ErrorCode.LEAVE_IN_PAST);
        }

        Map<LocalDate, WorkSchedule> calendar = officeCalendarService.schedulesOf(employee.officeId(), start, end);
        List<LocalDate> workingDays = calendar.entrySet().stream()
                .filter(e -> e.getValue().isWorkingDay())
                .map(Map.Entry::getKey)
                .sorted()
                .toList();
        BigDecimal days = draft.part() == LeavePart.FULL_DAY ? BigDecimal.valueOf(workingDays.size()) : HALF;
        boolean shortNotice = type.isNoticeRequired() && start.isBefore(today.plusDays(minNotice));
        LocalDate deadline = type.isNoticeRequired() ? start.minusDays(minNotice) : null;
        boolean needsHr = !workingDays.isEmpty() && days.compareTo(BigDecimal.valueOf(
                policySettings.getInt(HR_STEP_MIN_DAYS, employee.officeId(), start))) >= 0;

        ErrorCode problem = null;
        if (workingDays.isEmpty()) {
            problem = ErrorCode.LEAVE_NO_WORKING_DAY;
        } else if (type.getMaxDaysPerRequest() != null && days.compareTo(type.getMaxDaysPerRequest()) > 0) {
            problem = ErrorCode.LEAVE_TYPE_MAX_DAYS;
        } else if (overlaps(employee.id(), draft, workingDays)) {
            problem = ErrorCode.LEAVE_OVERLAP;
        }
        BigDecimal available = null;
        if (type.isDeductsBalance()) {
            balanceService.ensureAccrued(employee, today);
            available = balanceService.balanceOf(employee, start.getYear()).available();
            if (problem == null && days.compareTo(available) > 0) {
                problem = ErrorCode.LEAVE_INSUFFICIENT_BALANCE;
            }
        }
        return new Evaluation(draft, type, days, workingDays, shortNotice, minNotice, deadline, backdated, needsHr,
                available, problem);
    }

    // Trùng nếu một ngày làm việc của đơn mới đã thuộc đơn nghỉ hoặc đơn WFH đang chờ / đã duyệt ở cùng buổi.
    private boolean overlaps(UUID employeeId, LeaveDraft draft, List<LocalDate> workingDays) {
        EnumSet<LeaveRequestStatus> holding = EnumSet.of(LeaveRequestStatus.PENDING, LeaveRequestStatus.APPROVED);
        List<LeaveRequest> existing = requestRepository.findOverlapping(employeeId, draft.startDate(),
                draft.endDate(), holding);
        boolean leave = existing.stream()
                .filter(r -> r.getPart().overlaps(draft.part()))
                .anyMatch(r -> workingDays.stream().anyMatch(r::covers));
        return leave || remoteWorkRepository.findInRange(List.of(employeeId), draft.startDate(), draft.endDate(), holding)
                .stream()
                .filter(r -> r.getPart().overlaps(draft.part()))
                .anyMatch(r -> workingDays.contains(r.getWorkDate()));
    }

    private static Evaluation problem(LeaveDraft draft, LeaveType type, int minNotice, ErrorCode code) {
        return new Evaluation(draft, type, BigDecimal.ZERO, List.of(), false, minNotice, null, false, false, null,
                code);
    }

    // ===== Tiện ích =====

    // Tiêu đề ở hộp việc của người duyệt, vd "[Gấp] Nguyễn An · Phép năm 05/11/2026 (buổi sáng)".
    static String title(EmployeeSummary employee, LeaveType type, LeaveRequest r, boolean urgent) {
        String when;
        if (r.getStartDate().equals(r.getEndDate())) {
            when = r.getStartDate().format(DAY) + switch (r.getPart()) {
                case MORNING -> " (buổi sáng)";
                case AFTERNOON -> " (buổi chiều)";
                case FULL_DAY -> "";
            };
        } else {
            when = "%s – %s (%s ngày)".formatted(r.getStartDate().format(DAY), r.getEndDate().format(DAY),
                    r.getDays().stripTrailingZeros().toPlainString());
        }
        return "%s%s · %s %s".formatted(urgent ? "[Gấp] " : "", employee.fullName(), type.getName(), when);
    }

    LocalDate today(EmployeeSummary employee) {
        ZoneId zone = employee.officeId() == null ? DEFAULT_ZONE
                : officeCalendarService.zoneOf(employee.officeId()).orElse(DEFAULT_ZONE);
        return LocalDate.now(clock.withZone(zone));
    }

    private LeaveRequest ownRequest(UUID id) {
        return requestRepository.findById(id)
                .filter(this::isMine)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Leave request not found"));
    }

    private boolean isMine(LeaveRequest request) {
        return currentUserProvider.employeeId().map(request.getEmployeeId()::equals).orElse(false);
    }

    private EmployeeSummary currentEmployee() {
        UUID employeeId = currentUserProvider.requireEmployeeId();
        return employeeQueryService.findById(employeeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Employee not found"));
    }

    private static LeaveRequestResponse response(LeaveRequest request, EmployeeSummary employee) {
        return LeaveRequestResponse.of(request, employee == null ? null : employee.employeeCode(),
                employee == null ? null : employee.fullName());
    }
}
