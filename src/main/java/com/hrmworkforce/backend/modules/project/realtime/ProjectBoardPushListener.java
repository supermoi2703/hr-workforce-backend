package com.hrmworkforce.backend.modules.project.realtime;

import com.hrmworkforce.backend.modules.project.event.TaskBoardChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

/*
 Báo cho trình duyệt đang mở bảng việc rằng dự án có thay đổi. Chỉ gửi sau commit (rollback thì không có gì để báo),
 và một transaction đổi nhiều việc cùng dự án chỉ gửi một tín hiệu: vì vậy không dùng @TransactionalEventListener
 (nó chạy mỗi sự kiện một lần) mà gom projectId vào một TransactionSynchronization đăng ký một lần mỗi transaction.
 Lỗi gửi chỉ ghi log; client vẫn có REST để tải lại.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProjectBoardPushListener {

    static final String DESTINATION_PREFIX = "/topic/projects/";
    static final String DESTINATION_SUFFIX = "/board";

    private final SimpMessagingTemplate messagingTemplate;

    @EventListener
    public void onChanged(TaskBoardChangedEvent event) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            send(event.projectId()); // không có transaction: dữ liệu đã ghi xong, gửi luôn
            return;
        }
        PendingSignals pending = TransactionSynchronizationManager.getSynchronizations().stream()
                .filter(PendingSignals.class::isInstance).map(PendingSignals.class::cast).findFirst()
                .orElseGet(() -> {
                    PendingSignals created = new PendingSignals();
                    TransactionSynchronizationManager.registerSynchronization(created);
                    return created;
                });
        pending.projectIds.add(event.projectId());
    }

    private void send(UUID projectId) {
        try {
            messagingTemplate.convertAndSend(DESTINATION_PREFIX + projectId + DESTINATION_SUFFIX,
                    new BoardSignal(projectId.toString()));
        } catch (RuntimeException e) {
            log.warn("Could not push board signal for project {}", projectId, e);
        }
    }

    // JSON {"projectId": "..."}; dùng record vì convertAndSend(đích, Map) trùng chữ ký với bản có header
    record BoardSignal(String projectId) {
    }

    private final class PendingSignals implements TransactionSynchronization {

        private final Set<UUID> projectIds = new LinkedHashSet<>();

        @Override
        public void afterCommit() {
            projectIds.forEach(ProjectBoardPushListener.this::send);
        }
    }
}
