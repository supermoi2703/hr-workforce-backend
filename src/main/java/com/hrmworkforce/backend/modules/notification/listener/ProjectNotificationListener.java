package com.hrmworkforce.backend.modules.notification.listener;

import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.service.NotificationParams;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import com.hrmworkforce.backend.modules.project.event.AllocationChangedEvent;
import com.hrmworkforce.backend.modules.project.event.ProjectManagerChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.Objects;

/**
 * Dự án → thông báo (project/README mục 8.8).
 * <ul>
 *   <li>Kết thúc phân bổ (percent 0, không qua duyệt): báo người được phân bổ.</li>
 *   <li>Phân bổ bắt đầu / đổi: KHÔNG báo ở đây. Việc đó luôn qua duyệt, người được phân bổ và quản lý trực tiếp là người
 *       theo dõi nên đã nhận {@code APPROVAL_COMPLETED}; báo thêm thì thành hai thông báo cho một việc.</li>
 *   <li>Đổi PM: báo PM mới và PM cũ.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProjectNotificationListener {

    private final NotificationService notificationService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onAllocationChanged(AllocationChangedEvent event) {
        if (event.percent() != 0) {
            return;
        }
        try {
            // Event kết thúc mang from = ngày đầu tiên không còn phân bổ.
            notificationService.notifyEmployees(NotificationType.ALLOCATION_ENDED, List.of(event.employeeId()),
                    NotificationParams.of("projectCode", event.projectCode(),
                            "lastDay", event.from() == null ? null : event.from().minusDays(1)),
                    projectLink(event.projectCode(), "members"));
        } catch (RuntimeException e) {
            log.warn("Could not notify employee {} about ended allocation in {}", event.employeeId(),
                    event.projectCode(), e);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onManagerChanged(ProjectManagerChangedEvent event) {
        if (Objects.equals(event.previousEmployeeId(), event.newEmployeeId())) {
            return;
        }
        try {
            var params = NotificationParams.of("projectCode", event.projectCode(),
                    "effectiveFrom", event.effectiveFrom());
            String link = projectLink(event.projectCode(), null);
            if (event.newEmployeeId() != null) {
                notificationService.notifyEmployees(NotificationType.PROJECT_MANAGER_ASSIGNED,
                        List.of(event.newEmployeeId()), params, link);
            }
            if (event.previousEmployeeId() != null) {
                notificationService.notifyEmployees(NotificationType.PROJECT_MANAGER_REMOVED,
                        List.of(event.previousEmployeeId()), params, link);
            }
        } catch (RuntimeException e) {
            log.warn("Could not notify PMs of project {}", event.projectCode(), e);
        }
    }

    static String projectLink(String projectCode, String tab) {
        String base = "/projects/" + projectCode;
        return tab == null ? base : base + "?tab=" + tab;
    }
}
