package com.hrmworkforce.backend.modules.leave.service;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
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

// Áp kết quả yêu cầu hủy đơn WFH đã duyệt. Từ chối / rút: đơn vẫn là đơn đã duyệt.
@Component
@RequiredArgsConstructor
public class RemoteWorkCancelApprovalHandler implements ApprovalHandler {

    private final RemoteWorkRequestRepository requestRepository;
    private final ApplicationEventPublisher eventPublisher;

    @Override
    public ApprovalType type() {
        return ApprovalType.WFH_CANCEL;
    }

    @Override
    public void onApproved(ApprovalOutcome outcome) {
        RemoteWorkRequest request = RemoteWorkApprovalHandler.load(requestRepository, outcome);
        request.setStatus(LeaveRequestStatus.CANCELLED);
        request.setCancelStatus(ApprovalStatus.APPROVED);
        eventPublisher.publishEvent(new LeaveDaysChangedEvent(request.getEmployeeId(), request.getWorkDate(),
                request.getWorkDate()));
    }

    @Override
    public void onRejected(ApprovalOutcome outcome) {
        RemoteWorkApprovalHandler.load(requestRepository, outcome).setCancelStatus(ApprovalStatus.REJECTED);
    }

    @Override
    public void onWithdrawn(ApprovalOutcome outcome) {
        RemoteWorkApprovalHandler.load(requestRepository, outcome).setCancelStatus(ApprovalStatus.WITHDRAWN);
    }
}
