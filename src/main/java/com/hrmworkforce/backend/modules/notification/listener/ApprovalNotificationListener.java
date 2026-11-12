package com.hrmworkforce.backend.modules.notification.listener;

import com.hrmworkforce.backend.modules.approval.event.ApprovalCompletedEvent;
import com.hrmworkforce.backend.modules.approval.event.ApprovalReassignedEvent;
import com.hrmworkforce.backend.modules.approval.event.ApprovalStepStartedEvent;
import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.service.NotificationParams;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Bộ máy duyệt → thông báo. Chạy sau khi lần duyệt đã commit, trong transaction riêng: lỗi ở đây chỉ ghi log, không
 * bao giờ làm hỏng lần duyệt (approval/README mục 6).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ApprovalNotificationListener {

    private final NotificationService notificationService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onStepStarted(ApprovalStepStartedEvent event) {
        try {
            notificationService.notifyUsers(NotificationType.APPROVAL_PENDING, event.approverUserIds(),
                    params(event.requestId(), event.type().name(), event.title()), link(event.requestId()));
        } catch (RuntimeException e) {
            log.warn("Could not notify approvers of approval {}", event.requestId(), e);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onReassigned(ApprovalReassignedEvent event) {
        try {
            notificationService.notifyUsers(NotificationType.APPROVAL_REASSIGNED, event.addedUserIds(),
                    params(event.requestId(), event.type().name(), event.title()), link(event.requestId()));
        } catch (RuntimeException e) {
            log.warn("Could not notify new approvers of approval {}", event.requestId(), e);
        }
    }

    /**
     * Người tạo + người theo dõi, trừ chính người vừa thao tác: tự rút đơn của mình thì không báo cho mình, nhưng module
     * rút hộ (đổi PM, đóng dự án, nghỉ việc…) thì người tạo vẫn được báo.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onCompleted(ApprovalCompletedEvent event) {
        try {
            Set<UUID> recipients = new LinkedHashSet<>();
            recipients.add(event.requesterUserId());
            recipients.addAll(event.watcherUserIds());
            if (event.actorUserId() != null) {
                recipients.remove(event.actorUserId());
            }
            var params = NotificationParams.of("requestId", event.requestId(), "approvalType", event.type().name(),
                    "title", event.title(), "status", event.status().name(), "comment", event.comment());
            notificationService.notifyUsers(NotificationType.APPROVAL_COMPLETED, recipients, params,
                    link(event.requestId()));
        } catch (RuntimeException e) {
            log.warn("Could not notify requester / watchers of approval {}", event.requestId(), e);
        }
    }

    private static Map<String, Object> params(UUID requestId, String type, String title) {
        return NotificationParams.of("requestId", requestId, "approvalType", type, "title", title);
    }

    static String link(UUID requestId) {
        return "/approvals/" + requestId;
    }
}
