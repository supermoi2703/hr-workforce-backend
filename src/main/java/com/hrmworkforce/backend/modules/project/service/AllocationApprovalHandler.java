package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalHandler;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalOutcome;
import com.hrmworkforce.backend.modules.project.enums.AllocationRequestStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** Áp kết quả duyệt đề xuất phân bổ (loại {@code ALLOCATION}). */
@Component
@RequiredArgsConstructor
public class AllocationApprovalHandler implements ApprovalHandler {

    private final AllocationApplier applier;

    @Override
    public ApprovalType type() {
        return ApprovalType.ALLOCATION;
    }

    @Override
    public void onApproved(ApprovalOutcome outcome) {
        applier.approve(outcome.refId());
    }

    @Override
    public void onRejected(ApprovalOutcome outcome) {
        applier.close(outcome.refId(), AllocationRequestStatus.REJECTED);
    }

    @Override
    public void onWithdrawn(ApprovalOutcome outcome) {
        applier.close(outcome.refId(), AllocationRequestStatus.WITHDRAWN);
    }
}
