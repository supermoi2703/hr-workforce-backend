package com.hrmworkforce.backend.modules.leave.service;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalHandler;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalOutcome;
import com.hrmworkforce.backend.modules.leave.entity.LeaveRequest;
import com.hrmworkforce.backend.modules.leave.enums.LeaveRequestStatus;
import com.hrmworkforce.backend.modules.leave.event.LeaveDaysChangedEvent;
import com.hrmworkforce.backend.modules.leave.repository.LeaveRequestRepository;
import com.hrmworkforce.backend.modules.leave.repository.LeaveTypeRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.Clock;

/*
 Áp kết quả duyệt đơn nghỉ (leave.md mục 5). Duyệt: trừ phép chính thức (loại trừ quỹ phép năm) và báo bảng công tính
 lại các ngày nghỉ. Từ chối / rút: trả phép tạm giữ. Chạy trong transaction của lần duyệt (xem ApprovalHandler).
 */
@Component
@RequiredArgsConstructor
public class LeaveApprovalHandler implements ApprovalHandler {

    private final LeaveRequestRepository requestRepository;
    private final LeaveTypeRepository typeRepository;
    private final LeaveBalanceService balanceService;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    @Override
    public ApprovalType type() {
        return ApprovalType.LEAVE;
    }

    @Override
    public void onApproved(ApprovalOutcome outcome) {
        LeaveRequest request = load(requestRepository, outcome);
        if (deductsBalance(request)) {
            balanceService.deduct(request);
        }
        decide(request, LeaveRequestStatus.APPROVED);
        eventPublisher.publishEvent(new LeaveDaysChangedEvent(request.getEmployeeId(), request.getStartDate(),
                request.getEndDate()));
    }

    @Override
    public void onRejected(ApprovalOutcome outcome) {
        close(load(requestRepository, outcome), LeaveRequestStatus.REJECTED, "Trả tạm giữ khi đơn bị từ chối");
    }

    @Override
    public void onWithdrawn(ApprovalOutcome outcome) {
        close(load(requestRepository, outcome), LeaveRequestStatus.WITHDRAWN, "Trả tạm giữ khi rút đơn");
    }

    private void close(LeaveRequest request, LeaveRequestStatus status, String note) {
        if (deductsBalance(request)) {
            balanceService.release(request, note);
        }
        decide(request, status);
    }

    private boolean deductsBalance(LeaveRequest request) {
        return typeRepository.findById(request.getLeaveTypeCode()).orElseThrow().isDeductsBalance();
    }

    private void decide(LeaveRequest request, LeaveRequestStatus status) {
        request.setStatus(status);
        request.setDecidedAt(clock.instant());
    }

    static LeaveRequest load(LeaveRequestRepository repository, ApprovalOutcome outcome) {
        return repository.findById(outcome.refId())
                .orElseThrow(() -> new IllegalStateException("Leave request not found: " + outcome.refId()));
    }
}
