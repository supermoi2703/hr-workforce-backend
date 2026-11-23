package com.hrmworkforce.backend.modules.overtime.service;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalHandler;
import com.hrmworkforce.backend.modules.approval.spi.ApprovalOutcome;
import com.hrmworkforce.backend.modules.overtime.entity.OvertimeRequest;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeCloseReason;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeStatus;
import com.hrmworkforce.backend.modules.overtime.event.OvertimeChangedEvent;
import com.hrmworkforce.backend.modules.overtime.repository.OvertimeRequestRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

import java.time.Clock;

/*
 Áp kết quả duyệt khai báo làm thêm (CLAIMED): duyệt -> ACTIVE, từ chối -> REJECTED, rút -> CANCELLED. Chạy trong giao
 dịch của lần duyệt, không gửi thông báo (người khai đã nhận APPROVAL_COMPLETED); chỉ phát OvertimeChangedEvent.
 */
@Component
@RequiredArgsConstructor
public class OvertimeApprovalHandler implements ApprovalHandler {

    private final OvertimeRequestRepository repository;
    private final ApplicationEventPublisher eventPublisher;
    private final Clock clock;

    @Override
    public ApprovalType type() {
        return ApprovalType.OVERTIME;
    }

    @Override
    public void onApproved(ApprovalOutcome outcome) {
        decide(outcome, OvertimeStatus.ACTIVE);
    }

    @Override
    public void onRejected(ApprovalOutcome outcome) {
        OvertimeRequest r = decide(outcome, OvertimeStatus.REJECTED);
        r.setResponseNote(outcome.comment());
    }

    @Override
    public void onWithdrawn(ApprovalOutcome outcome) {
        OvertimeRequest r = decide(outcome, OvertimeStatus.CANCELLED);
        if (r.getCloseReason() == null) {
            r.setCloseReason(OvertimeCloseReason.WITHDRAWN);
        }
    }

    private OvertimeRequest decide(ApprovalOutcome outcome, OvertimeStatus status) {
        OvertimeRequest r = repository.findById(outcome.refId())
                .orElseThrow(() -> new IllegalStateException("Overtime request not found: " + outcome.refId()));
        r.setStatus(status);
        r.setRespondedAt(clock.instant());
        eventPublisher.publishEvent(new OvertimeChangedEvent(r.getId(), r.getEmployeeId(), r.getWorkDate(), status));
        return r;
    }
}
