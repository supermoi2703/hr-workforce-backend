package com.hrmworkforce.backend.modules.worklog.service;

import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.service.NotificationParams;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import com.hrmworkforce.backend.modules.worklog.event.WorklogDeletedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;

// Thông báo sau commit, giao dịch riêng: lỗi gửi chỉ ghi log, không làm hỏng lần xoá.
@Slf4j
@Component
@RequiredArgsConstructor
public class WorklogListeners {

    private final NotificationService notificationService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onDeleted(WorklogDeletedEvent event) {
        try {
            notificationService.notifyEmployees(NotificationType.WORKLOG_DELETED, List.of(event.employeeId()),
                    NotificationParams.of("taskKey", event.taskKey(), "workDate", event.workDate(),
                            "minutes", event.minutes(), "deletedByName", event.deletedByName()),
                    taskLink(event.taskKey()));
        } catch (RuntimeException e) {
            log.warn("Could not notify employee {} about a deleted worklog on {}", event.employeeId(),
                    event.taskKey(), e);
        }
    }

    // Khoá việc là <mã dự án>-<số> (TaskService), nên mã dự án là phần trước dấu gạch cuối.
    static String taskLink(String taskKey) {
        int dash = taskKey.lastIndexOf('-');
        String projectCode = dash > 0 ? taskKey.substring(0, dash) : taskKey;
        return "/projects/" + projectCode + "?tab=list&task=" + taskKey;
    }
}
