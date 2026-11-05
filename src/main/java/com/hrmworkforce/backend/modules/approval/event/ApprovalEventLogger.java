package com.hrmworkforce.backend.modules.approval.event;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Tạm thời chỉ ghi log sau khi commit. Module thông báo (sau này) nghe hai event này để gửi thông báo / email.
 */
@Slf4j
@Component
public class ApprovalEventLogger {

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onStepStarted(ApprovalStepStartedEvent event) {
        log.info("Approval {} ({} {}) step {} waiting for {} approver(s)", event.requestId(), event.type(),
                event.refId(), event.stepNo(), event.approverUserIds().size());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onReassigned(ApprovalReassignedEvent event) {
        log.info("Approval {} ({} {}) step {} reassigned ({}) to {} approver(s)", event.requestId(), event.type(),
                event.refId(), event.stepNo(), event.reason(), event.addedUserIds().size());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCompleted(ApprovalCompletedEvent event) {
        log.info("Approval {} ({} {}) completed: {}", event.requestId(), event.type(), event.refId(), event.status());
    }
}
