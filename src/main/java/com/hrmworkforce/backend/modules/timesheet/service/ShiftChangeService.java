package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.approval.dto.StepSpec;
import com.hrmworkforce.backend.modules.approval.dto.SubmitApproval;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.enums.ApproverRule;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.calendar.dto.WorkSchedule;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.MyWorkScheduleResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.PersonalScheduleResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.ShiftChangeCreateRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.ShiftChangeResponse;
import com.hrmworkforce.backend.modules.timesheet.entity.EmployeeWorkSchedule;
import com.hrmworkforce.backend.modules.timesheet.entity.ShiftChangeRequest;
import com.hrmworkforce.backend.modules.timesheet.enums.ShiftChangeStatus;
import com.hrmworkforce.backend.modules.timesheet.repository.ShiftChangeRequestRepository;
import com.hrmworkforce.backend.modules.timesheet.service.WorkScheduleService.AppliedSchedule;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/*
 Đăng ký giờ làm riêng (docs/policies/flexible-hours.md). Nhân viên chọn giờ bắt đầu, quản lý trực tiếp duyệt,
 giờ mới áp dụng từ ngày hôm sau ngày duyệt (ShiftChangeApprovalHandler).
 */
@Service
@RequiredArgsConstructor
public class ShiftChangeService {

    static final String START_EARLIEST = "schedule.start_earliest";
    static final String START_LATEST = "schedule.start_latest";
    static final String START_STEP = "schedule.start_step_minutes";
    static final String EFFECTIVE_DELAY = "schedule.effective_delay_days";
    static final String MAX_CHANGES_PER_MONTH = "schedule.max_changes_per_month";

    private final ShiftChangeRequestRepository requestRepository;
    private final WorkScheduleService workScheduleService;
    private final EmployeeQueryService employeeQueryService;
    private final ApprovalService approvalService;
    private final PolicySettings policySettings;
    private final CurrentUserProvider currentUserProvider;

    @Transactional
    public ShiftChangeResponse submit(ShiftChangeCreateRequest command) {
        EmployeeSummary employee = currentEmployee();
        LocalDate today = workScheduleService.today(employee);
        LocalTime start = command.startTime();
        if (start != null && !allowedStartTimes(employee, today).contains(start.withSecond(0).withNano(0))) {
            throw new BusinessException(ErrorCode.SHIFT_START_OUT_OF_RANGE);
        }
        if (requestRepository.findFirstByEmployeeIdAndStatus(employee.id(), ShiftChangeStatus.PENDING).isPresent()) {
            throw new BusinessException(ErrorCode.SHIFT_REQUEST_PENDING);
        }
        // Nếu duyệt ngay hôm nay thì giờ mới áp dụng từ ngày này: so với giờ đang áp dụng ở ngày đó.
        // Xin quay về giờ văn phòng khi không có giờ riêng, hoặc xin đúng giờ đang áp dụng → không đổi gì.
        LocalDate projected = today.plusDays(policySettings.getInt(EFFECTIVE_DELAY, employee.officeId(), today));
        boolean unchanged = start == null
                ? workScheduleService.personalOn(employee, projected).isEmpty()
                : start.withSecond(0).withNano(0).equals(
                        workScheduleService.scheduleOn(employee, projected).schedule().morningStart());
        if (unchanged) {
            throw new BusinessException(ErrorCode.SHIFT_UNCHANGED);
        }
        int maxPerMonth = policySettings.getInt(MAX_CHANGES_PER_MONTH, employee.officeId(), today);
        long approvedThisMonth = requestRepository.countByEmployeeIdAndStatusAndEffectiveFromBetween(employee.id(),
                ShiftChangeStatus.APPROVED, projected.withDayOfMonth(1), projected.withDayOfMonth(projected.lengthOfMonth()));
        if (approvedThisMonth >= maxPerMonth) {
            throw new BusinessException(ErrorCode.SHIFT_CHANGE_LIMIT_REACHED);
        }

        ShiftChangeRequest request = new ShiftChangeRequest();
        request.setEmployeeId(employee.id());
        request.setStartTime(start == null ? null : start.withSecond(0).withNano(0));
        request.setReason(command.reason());
        request.setStatus(ShiftChangeStatus.PENDING);
        request = requestRepository.save(request);

        approvalService.submit(new SubmitApproval(ApprovalType.SHIFT_CHANGE, request.getId(),
                employee.fullName() + " · " + titleOf(request.getStartTime()), command.reason(),
                List.of(StepSpec.of("Quản lý trực tiếp", ApproverRule.DIRECT_MANAGER)), List.of()));
        return ShiftChangeResponse.of(request);
    }

    // Rút đơn đăng ký giờ đang chờ duyệt (chỉ người gửi). ShiftChangeApprovalHandler ghi trạng thái WITHDRAWN.
    @Transactional
    public ShiftChangeResponse withdraw(UUID id, String reason) {
        UUID employeeId = currentUserProvider.requireEmployeeId();
        ShiftChangeRequest request = requestRepository.findById(id)
                .filter(r -> r.getEmployeeId().equals(employeeId))
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Schedule request not found"));
        if (request.getStatus() != ShiftChangeStatus.PENDING) {
            throw new BusinessException(ErrorCode.APPROVAL_NOT_PENDING);
        }
        approvalService.withdrawByModule(ApprovalType.SHIFT_CHANGE, id, reason);
        return ShiftChangeResponse.of(request);
    }

    @Transactional(readOnly = true)
    public List<ShiftChangeResponse> mine() {
        return requestRepository.findTop20ByEmployeeIdOrderByCreatedAtDesc(currentUserProvider.requireEmployeeId())
                .stream().map(ShiftChangeResponse::of).toList();
    }

    @Transactional(readOnly = true)
    public MyWorkScheduleResponse mySchedule() {
        EmployeeSummary employee = currentEmployee();
        LocalDate today = workScheduleService.today(employee);
        AppliedSchedule applied = workScheduleService.scheduleOn(employee, today);
        List<EmployeeWorkSchedule> rows = workScheduleService.history(employee.id());
        // Giờ riêng đã duyệt nhưng chưa tới ngày áp dụng.
        Optional<PersonalScheduleResponse> upcoming = rows.stream()
                .filter(row -> row.getEffectiveFrom().isAfter(today) && Objects.equals(row.getOfficeId(), employee.officeId()))
                .min(Comparator.comparing(EmployeeWorkSchedule::getEffectiveFrom))
                .map(PersonalScheduleResponse::of);
        ShiftChangeResponse pending = requestRepository
                .findFirstByEmployeeIdAndStatus(employee.id(), ShiftChangeStatus.PENDING)
                .map(ShiftChangeResponse::of).orElse(null);
        List<PersonalScheduleResponse> history = rows.stream().map(PersonalScheduleResponse::of).toList();
        WorkSchedule schedule = applied.schedule();
        return new MyWorkScheduleResponse(today, applied.source(), schedule.morningStart(), schedule.afternoonEnd(),
                WorkSchedule.LUNCH_START, WorkSchedule.LUNCH_END, upcoming.orElse(null), pending, history,
                allowedStartTimes(employee, today));
    }

    // Các giờ bắt đầu được chọn: từ start_earliest tới start_latest, bước start_step_minutes.
    List<LocalTime> allowedStartTimes(EmployeeSummary employee, LocalDate today) {
        LocalTime earliest = time(START_EARLIEST, employee, today);
        LocalTime latest = time(START_LATEST, employee, today);
        int step = policySettings.getInt(START_STEP, employee.officeId(), today);
        List<LocalTime> result = new ArrayList<>();
        // Giờ bắt đầu phải trước nghỉ trưa, nên vòng lặp không bao giờ qua nửa đêm.
        for (LocalTime t = earliest; !t.isAfter(latest) && t.isBefore(WorkSchedule.LUNCH_START); t = t.plusMinutes(step)) {
            result.add(t);
        }
        return result;
    }

    private LocalTime time(String key, EmployeeSummary employee, LocalDate today) {
        String raw = policySettings.getString(key, employee.officeId(), today);
        try {
            return LocalTime.parse(raw.strip());
        } catch (DateTimeParseException e) {
            throw new IllegalStateException("Policy " + key + " must be HH:mm, got '" + raw + "'", e);
        }
    }

    private EmployeeSummary currentEmployee() {
        UUID employeeId = currentUserProvider.requireEmployeeId();
        return employeeQueryService.findById(employeeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Employee not found"));
    }

    static String titleOf(LocalTime start) {
        return start == null ? "Đăng ký quay về giờ làm của văn phòng"
                : "Đăng ký giờ làm %s–%s".formatted(start, start.plus(WorkSchedule.DAY_SPAN));
    }
}
