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
import com.hrmworkforce.backend.modules.employee.enums.EmploymentType;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.RemoteWorkCreate;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.RemoteWorkDetail;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.RemoteWorkDraft;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.RemoteWorkPreview;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.RemoteWorkResponse;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.RemoteWorkUsage;
import com.hrmworkforce.backend.modules.leave.entity.RemoteWorkRequest;
import com.hrmworkforce.backend.modules.leave.enums.LeavePart;
import com.hrmworkforce.backend.modules.leave.enums.LeaveRequestStatus;
import com.hrmworkforce.backend.modules.leave.repository.LeaveRequestRepository;
import com.hrmworkforce.backend.modules.leave.repository.RemoteWorkRequestRepository;
import com.hrmworkforce.backend.modules.leave.spi.EmployeeScheduleProvider;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/*
 Đơn làm từ xa (docs/policies/remote-work.md). Kiểm tra khi gửi, theo thứ tự:
  1. đối tượng: chỉ nhân viên chính thức (thử việc, thực tập theo tham số; cộng tác viên không);
  2. ngày chưa qua, là ngày làm việc;
  3. gửi trong ngày: chủ động phải trước giờ bắt đầu của phần WFH, khách quan trước giờ kết thúc của ngày;
  4. không trùng buổi với đơn nghỉ / đơn WFH đang chờ hoặc đã duyệt;
  5. chủ động: không vượt giới hạn tuần, tháng (tính cả đơn đang chờ). Khách quan không giới hạn.
 Gửi muộn hơn remote.min_notice_days vẫn gửi được nhưng đơn bị đánh dấu "gấp". Quản lý trực tiếp duyệt.
 */
@Service
@RequiredArgsConstructor
public class RemoteWorkService {

    static final String MAX_PER_WEEK = "remote.max_personal_days_per_week";
    static final String MAX_PER_MONTH = "remote.max_personal_days_per_month";
    static final String MIN_NOTICE_DAYS = "remote.min_notice_days";
    static final String ALLOW_PROBATION = "remote.allow_probation";
    static final String ALLOW_INTERN = "remote.allow_intern";

    private static final Set<LeaveRequestStatus> HOLDING =
            EnumSet.of(LeaveRequestStatus.PENDING, LeaveRequestStatus.APPROVED);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MM/yyyy");

    private final RemoteWorkRequestRepository requestRepository;
    private final LeaveRequestRepository leaveRepository;
    private final EmployeeScheduleProvider scheduleProvider;
    private final OfficeCalendarService officeCalendarService;
    private final EmployeeQueryService employeeQueryService;
    private final ApprovalService approvalService;
    private final DataScopeService dataScopeService;
    private final PolicySettings policySettings;
    private final CurrentUserProvider currentUserProvider;
    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    // Xem trước đơn (không lưu): giao diện hiện số ngày đã dùng, cảnh báo gấp, lỗi sẽ gặp nếu gửi.
    @Transactional(readOnly = true)
    public RemoteWorkPreview preview(RemoteWorkDraft draft) {
        return evaluate(currentEmployee(), draft);
    }

    @Transactional
    public RemoteWorkResponse submit(RemoteWorkCreate command) {
        EmployeeSummary employee = currentEmployee();
        // Cùng khóa với đơn nghỉ: đơn nghỉ và đơn WFH gửi cùng lúc không trùng ngày được.
        jdbcTemplate.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null,
                "leave:" + employee.id());
        RemoteWorkDraft draft = command.draft();
        RemoteWorkPreview ev = evaluate(employee, draft);
        if (ev.problem() != null) {
            throw new BusinessException(ErrorCode.valueOf(ev.problem()));
        }

        RemoteWorkRequest request = new RemoteWorkRequest();
        request.setEmployeeId(employee.id());
        request.setWorkDate(draft.workDate());
        request.setPart(draft.part());
        request.setReason(draft.reason());
        request.setDetail(command.detail().strip());
        request.setShortNotice(ev.shortNotice());
        request.setStatus(LeaveRequestStatus.PENDING);
        request = requestRepository.save(request);

        approvalService.submit(new SubmitApproval(ApprovalType.WFH, request.getId(),
                title(employee, request, request.isShortNotice()), summary(employee, request),
                List.of(StepSpec.of("Quản lý trực tiếp", ApproverRule.DIRECT_MANAGER)), List.of()));
        return response(request, employee);
    }

    @Transactional(readOnly = true)
    public List<RemoteWorkResponse> mine() {
        EmployeeSummary employee = currentEmployee();
        return requestRepository.findTop50ByEmployeeIdOrderByWorkDateDesc(employee.id()).stream()
                .map(r -> response(r, employee)).toList();
    }

    // Số ngày WFH đã giữ của tuần và tháng hiện tại, kèm giới hạn.
    @Transactional(readOnly = true)
    public RemoteWorkUsage myUsage() {
        EmployeeSummary employee = currentEmployee();
        return usage(employee, today(employee));
    }

    // Người tạo, hoặc người thấy được bảng công của người đó (quản lý, HR) xem được đơn.
    @Transactional(readOnly = true)
    public RemoteWorkDetail detail(UUID id) {
        RemoteWorkRequest request = requestRepository.findById(id)
                .filter(r -> isMine(r) || dataScopeService.canAccessEmployee(PermissionCodes.ATTENDANCE_READ,
                        r.getEmployeeId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Remote work request not found"));
        EmployeeSummary employee = employeeQueryService.findById(request.getEmployeeId()).orElse(null);
        return new RemoteWorkDetail(response(request, employee),
                approvalService.findActiveOrLatest(ApprovalType.WFH, id).orElse(null),
                approvalService.findActiveOrLatest(ApprovalType.WFH_CANCEL, id).orElse(null));
    }

    // Rút đơn đang chờ duyệt, hoặc rút yêu cầu hủy đang chờ.
    @Transactional
    public RemoteWorkResponse withdraw(UUID id, String reason) {
        RemoteWorkRequest request = ownRequest(id);
        if (request.getStatus() == LeaveRequestStatus.PENDING) {
            approvalService.withdrawByModule(ApprovalType.WFH, id, reason);
        } else if (request.getCancelStatus() == ApprovalStatus.PENDING) {
            approvalService.withdrawByModule(ApprovalType.WFH_CANCEL, id, reason);
        } else {
            throw new BusinessException(ErrorCode.APPROVAL_NOT_PENDING);
        }
        return response(request, currentEmployee());
    }

    // Xin hủy đơn đã duyệt: yêu cầu duyệt mới, chỉ trước ngày WFH (remote-work.md mục 6).
    @Transactional
    public RemoteWorkResponse cancel(UUID id, String reason) {
        RemoteWorkRequest request = ownRequest(id);
        EmployeeSummary employee = currentEmployee();
        if (request.getStatus() != LeaveRequestStatus.APPROVED || request.getCancelStatus() == ApprovalStatus.PENDING
                || !request.getWorkDate().isAfter(today(employee))) {
            throw new BusinessException(ErrorCode.REMOTE_NOT_CANCELLABLE);
        }
        request.setCancelStatus(ApprovalStatus.PENDING);
        request.setCancelReason(reason.strip());
        approvalService.submit(new SubmitApproval(ApprovalType.WFH_CANCEL, request.getId(),
                "Hủy đơn · " + title(employee, request, false), request.getCancelReason(),
                List.of(StepSpec.of("Quản lý trực tiếp", ApproverRule.DIRECT_MANAGER)), List.of()));
        return response(request, employee);
    }

    // ===== Kiểm tra =====

    RemoteWorkPreview evaluate(EmployeeSummary employee, RemoteWorkDraft draft) {
        LocalDate today = today(employee);
        LocalDate day = draft.workDate();
        int minNotice = policySettings.getInt(MIN_NOTICE_DAYS, employee.officeId(), today);
        boolean shortNotice = day.isBefore(today.plusDays(minNotice));
        RemoteWorkUsage usage = usage(employee, day);
        BigDecimal days = draft.part() == LeavePart.FULL_DAY ? BigDecimal.ONE : new BigDecimal("0.5");
        ErrorCode problem = problem(employee, draft, today, days, usage);
        return new RemoteWorkPreview(day, draft.part(), draft.reason(), days, draft.reason().personal(), shortNotice,
                minNotice, usage, problem == null ? null : problem.name());
    }

    private ErrorCode problem(EmployeeSummary employee, RemoteWorkDraft draft, LocalDate today, BigDecimal days,
                              RemoteWorkUsage usage) {
        LocalDate day = draft.workDate();
        if (!eligible(employee, today)) {
            return ErrorCode.REMOTE_NOT_ELIGIBLE;
        }
        if (day.isBefore(today)) {
            return ErrorCode.REMOTE_IN_PAST;
        }
        WorkSchedule schedule = scheduleProvider.scheduleOn(employee, day);
        if (!schedule.isWorkingDay()) {
            return ErrorCode.REMOTE_NO_WORKING_DAY;
        }
        if (day.equals(today) && !LocalTime.now(clock.withZone(zoneOf(employee))).isBefore(deadline(draft, schedule))) {
            return ErrorCode.REMOTE_TOO_LATE;
        }
        if (overlaps(employee.id(), draft)) {
            return ErrorCode.REMOTE_OVERLAP;
        }
        if (draft.reason().personal()) {
            if (usage.personalWeek().add(days).compareTo(BigDecimal.valueOf(usage.maxPersonalWeek())) > 0) {
                return ErrorCode.REMOTE_WEEK_LIMIT;
            }
            if (usage.personalMonth().add(days).compareTo(BigDecimal.valueOf(usage.maxPersonalMonth())) > 0) {
                return ErrorCode.REMOTE_MONTH_LIMIT;
            }
        }
        return null;
    }

    private boolean eligible(EmployeeSummary employee, LocalDate today) {
        EmploymentType type = employee.employmentType();
        return type == EmploymentType.FULL_TIME
                || (type == EmploymentType.PROBATION
                && policySettings.getBoolean(ALLOW_PROBATION, employee.officeId(), today))
                || (type == EmploymentType.INTERN
                && policySettings.getBoolean(ALLOW_INTERN, employee.officeId(), today));
    }

    // Hạn gửi trong ngày: chủ động trước giờ bắt đầu của phần WFH; khách quan trước giờ kết thúc của ngày.
    private static LocalTime deadline(RemoteWorkDraft draft, WorkSchedule schedule) {
        if (!draft.reason().personal()) {
            return schedule.afternoonEnd();
        }
        return draft.part() == LeavePart.AFTERNOON ? WorkSchedule.LUNCH_END : schedule.morningStart();
    }

    private boolean overlaps(UUID employeeId, RemoteWorkDraft draft) {
        LocalDate day = draft.workDate();
        boolean leave = leaveRepository.findOverlapping(employeeId, day, day, HOLDING).stream()
                .anyMatch(r -> r.getPart().overlaps(draft.part()));
        return leave || requestRepository.findInRange(List.of(employeeId), day, day, HOLDING).stream()
                .anyMatch(r -> r.getPart().overlaps(draft.part()));
    }

    // Số ngày đã giữ (đơn đang chờ + đã duyệt) trong tuần và tháng chứa ngày đó.
    private RemoteWorkUsage usage(EmployeeSummary employee, LocalDate day) {
        LocalDate weekStart = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate weekEnd = weekStart.plusDays(6);
        LocalDate monthStart = day.withDayOfMonth(1);
        LocalDate monthEnd = day.with(TemporalAdjusters.lastDayOfMonth());
        LocalDate from = weekStart.isBefore(monthStart) ? weekStart : monthStart;
        LocalDate to = weekEnd.isAfter(monthEnd) ? weekEnd : monthEnd;
        BigDecimal personalWeek = BigDecimal.ZERO;
        BigDecimal personalMonth = BigDecimal.ZERO;
        BigDecimal objectiveMonth = BigDecimal.ZERO;
        for (RemoteWorkRequest r : requestRepository.findInRange(List.of(employee.id()), from, to, HOLDING)) {
            boolean inWeek = !r.getWorkDate().isBefore(weekStart) && !r.getWorkDate().isAfter(weekEnd);
            boolean inMonth = !r.getWorkDate().isBefore(monthStart) && !r.getWorkDate().isAfter(monthEnd);
            if (r.getReason().personal() && inWeek) {
                personalWeek = personalWeek.add(r.days());
            }
            if (r.getReason().personal() && inMonth) {
                personalMonth = personalMonth.add(r.days());
            }
            if (!r.getReason().personal() && inMonth) {
                objectiveMonth = objectiveMonth.add(r.days());
            }
        }
        return new RemoteWorkUsage(personalWeek, policySettings.getInt(MAX_PER_WEEK, employee.officeId(), day),
                personalMonth, policySettings.getInt(MAX_PER_MONTH, employee.officeId(), day), objectiveMonth);
    }

    // ===== Tiện ích =====

    // Tiêu đề ở hộp việc, vd "[Gấp] Nguyễn An · Làm từ xa 05/11/2026 (buổi sáng)".
    static String title(EmployeeSummary employee, RemoteWorkRequest r, boolean urgent) {
        String part = switch (r.getPart()) {
            case MORNING -> " (buổi sáng)";
            case AFTERNOON -> " (buổi chiều)";
            case FULL_DAY -> "";
        };
        return "%s%s · Làm từ xa %s%s".formatted(urgent ? "[Gấp] " : "", employee.fullName(),
                r.getWorkDate().format(DAY), part);
    }

    // Người duyệt thấy lý do và số ngày WFH trong tháng, tách hai nhóm (remote-work.md mục 4).
    private String summary(EmployeeSummary employee, RemoteWorkRequest r) {
        RemoteWorkUsage usage = usage(employee, r.getWorkDate());
        return "%s (%s): %s. Tháng %s: chủ động %s ngày, khách quan %s ngày, tính cả đơn này.".formatted(
                r.getReason().label(), r.getReason().personal() ? "chủ động" : "khách quan", r.getDetail(),
                r.getWorkDate().format(MONTH), plain(usage.personalMonth()), plain(usage.objectiveMonth()));
    }

    private static String plain(BigDecimal value) {
        return value.signum() == 0 ? "0" : value.stripTrailingZeros().toPlainString();
    }

    private ZoneId zoneOf(EmployeeSummary employee) {
        return employee.officeId() == null ? LeaveRequestService.DEFAULT_ZONE
                : officeCalendarService.zoneOf(employee.officeId()).orElse(LeaveRequestService.DEFAULT_ZONE);
    }

    private LocalDate today(EmployeeSummary employee) {
        return LocalDate.now(clock.withZone(zoneOf(employee)));
    }

    private RemoteWorkRequest ownRequest(UUID id) {
        return requestRepository.findById(id)
                .filter(this::isMine)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Remote work request not found"));
    }

    private boolean isMine(RemoteWorkRequest request) {
        return currentUserProvider.employeeId().map(request.getEmployeeId()::equals).orElse(false);
    }

    private EmployeeSummary currentEmployee() {
        UUID employeeId = currentUserProvider.requireEmployeeId();
        return employeeQueryService.findById(employeeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Employee not found"));
    }

    private static RemoteWorkResponse response(RemoteWorkRequest request, EmployeeSummary employee) {
        return RemoteWorkResponse.of(request, employee == null ? null : employee.employeeCode(),
                employee == null ? null : employee.fullName());
    }
}
