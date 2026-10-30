package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalHandler;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalOutcome;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import com.hrmworkforce.backend.modules.timesheet.entity.EmployeeWorkSchedule;
import com.hrmworkforce.backend.modules.timesheet.entity.ShiftChangeRequest;
import com.hrmworkforce.backend.modules.timesheet.enums.ShiftChangeStatus;
import com.hrmworkforce.backend.modules.timesheet.repository.EmployeeWorkScheduleRepository;
import com.hrmworkforce.backend.modules.timesheet.repository.ShiftChangeRequestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;

/*
 Áp kết quả duyệt đơn đăng ký giờ làm. Duyệt xong: giờ mới áp dụng từ ngày duyệt + schedule.effective_delay_days
 (mặc định ngày hôm sau). Dòng giờ riêng cũ được đóng lại, không sửa, để bảng công các ngày trước giữ nguyên.
 Chạy trong transaction của lần duyệt (xem ApprovalHandler).
 */
@Component
@RequiredArgsConstructor
public class ShiftChangeApprovalHandler implements ApprovalHandler {

    private final ShiftChangeRequestRepository requestRepository;
    private final EmployeeWorkScheduleRepository scheduleRepository;
    private final EmployeeQueryService employeeQueryService;
    private final WorkScheduleService workScheduleService;
    private final PolicySettings policySettings;
    private final Clock clock;

    @Override
    public ApprovalType type() {
        return ApprovalType.SHIFT_CHANGE;
    }

    @Override
    public void onApproved(ApprovalOutcome outcome) {
        ShiftChangeRequest request = load(outcome);
        EmployeeSummary employee = employeeQueryService.findById(request.getEmployeeId())
                .orElseThrow(() -> new IllegalStateException("Employee not found: " + request.getEmployeeId()));
        LocalDate approvedOn = workScheduleService.today(employee);
        LocalDate effectiveFrom = approvedOn.plusDays(
                policySettings.getInt(ShiftChangeService.EFFECTIVE_DELAY, employee.officeId(), approvedOn));

        for (EmployeeWorkSchedule row : scheduleRepository.findActiveFrom(employee.id(), effectiveFrom)) {
            if (row.getEffectiveFrom().isBefore(effectiveFrom)) {
                row.setEffectiveTo(effectiveFrom);
            } else {
                // Chưa từng áp dụng ngày nào: bỏ hẳn.
                scheduleRepository.delete(row);
            }
        }
        if (request.getStartTime() != null) {
            EmployeeWorkSchedule row = new EmployeeWorkSchedule();
            row.setEmployeeId(employee.id());
            row.setOfficeId(employee.officeId());
            row.setStartTime(request.getStartTime());
            row.setEffectiveFrom(effectiveFrom);
            row.setRequestId(request.getId());
            scheduleRepository.save(row);
        }
        request.setEffectiveFrom(effectiveFrom);
        decide(request, ShiftChangeStatus.APPROVED);
    }

    @Override
    public void onRejected(ApprovalOutcome outcome) {
        decide(load(outcome), ShiftChangeStatus.REJECTED);
    }

    @Override
    public void onWithdrawn(ApprovalOutcome outcome) {
        decide(load(outcome), ShiftChangeStatus.WITHDRAWN);
    }

    private ShiftChangeRequest load(ApprovalOutcome outcome) {
        return requestRepository.findById(outcome.refId())
                .orElseThrow(() -> new IllegalStateException("Shift change request not found: " + outcome.refId()));
    }

    private void decide(ShiftChangeRequest request, ShiftChangeStatus status) {
        request.setStatus(status);
        request.setDecidedAt(clock.instant());
    }
}
