package com.hrmworkforce.backend.support;

import com.hrmworkforce.backend.modules.approval.event.ApprovalCompletedEvent;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/** Ghi lại ApprovalCompletedEvent nhận được SAU COMMIT (chỉ có ở test không @Transactional). */
@Component
public class ApprovalEventRecorder {

    private final List<ApprovalCompletedEvent> completed = new CopyOnWriteArrayList<>();

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onCompleted(ApprovalCompletedEvent event) {
        completed.add(event);
    }

    public List<ApprovalCompletedEvent> completedOf(UUID requestId) {
        return completed.stream().filter(e -> e.requestId().equals(requestId)).toList();
    }

    public void reset() {
        completed.clear();
    }
}
