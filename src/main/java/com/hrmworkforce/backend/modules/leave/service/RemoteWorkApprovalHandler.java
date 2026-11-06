package com.hrmworkforce.backend.modules.leave.service;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalHandler;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalOutcome;
import com.hrmworkforce.backend.modules.leave.entity.RemoteWorkRequest;
import com.hrmworkforce.backend.modules.leave.enums.LeaveRequestStatus;
import com.hrmworkforce.backend.modules.leave.event.LeaveDaysChangedEvent;
import com.hrmworkforce.backend.modules.leave.repository.RemoteWorkRequestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.Clock;

// Áp kết quả duyệt đơn WFH. Duyệt thì bảng công ngày đó tính lại, kể cả khi duyệt sau ngày WFH (remote-work.md mục 6).
@Component
@RequiredArgsConstructor
public class RemoteWorkApprovalHandler implements ApprovalHandler {

    private final RemoteWorkRequestRepository requestRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    @Override
    public ApprovalType type() {
        return ApprovalType.WFH;
    }

    @Override
    public void onApproved(ApprovalOutcome outcome) {
        RemoteWorkRequest request = decide(outcome, LeaveRequestStatus.APPROVED);
        eventPublisher.publishEvent(new LeaveDaysChangedEvent(request.getEmployeeId(), request.getWorkDate(),
                request.getWorkDate()));
    }

    @Override
    public void onRejected(ApprovalOutcome outcome) {
        decide(outcome, LeaveRequestStatus.REJECTED);
    }

    @Override
    public void onWithdrawn(ApprovalOutcome outcome) {
        decide(outcome, LeaveRequestStatus.WITHDRAWN);
    }

    private RemoteWorkRequest decide(ApprovalOutcome outcome, LeaveRequestStatus status) {
        RemoteWorkRequest request = load(requestRepository, outcome);
        request.setStatus(status);
        request.setDecidedAt(clock.instant());
        return request;
    }

    static RemoteWorkRequest load(RemoteWorkRequestRepository repository, ApprovalOutcome outcome) {
        return repository.findById(outcome.refId())
                .orElseThrow(() -> new IllegalStateException("Remote work request not found: " + outcome.refId()));
    }
}
