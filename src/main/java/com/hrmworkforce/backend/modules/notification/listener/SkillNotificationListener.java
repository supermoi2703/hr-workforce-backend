package com.hrmworkforce.backend.modules.notification.listener;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.service.NotificationParams;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.skill.event.EmployeeSkillConfirmedEvent;
import com.hrmworkforce.backend.modules.skill.event.EmployeeSkillDeclaredEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Kỹ năng → thông báo (skill/README). Khai / đổi mức: báo quản lý trực tiếp trên sơ đồ tổ chức. Chưa báo HR có
 * {@code skill:verify}: chưa có hàm ngược "ai xác nhận được cho người này" (notification/README mục 6).
 * Xác nhận / chốt mức: báo nhân viên, kèm ghi chú.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SkillNotificationListener {

    static final String PENDING_LINK = "/skills?tab=pending";
    static final String MINE_LINK = "/skills?tab=mine";

    private final NotificationService notificationService;
    private final OrgQueryService orgQueryService;
    private final EmployeeQueryService employeeQueryService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onDeclared(EmployeeSkillDeclaredEvent event) {
        try {
            orgQueryService.managerOf(event.employeeId()).ifPresent(manager -> {
                String name = employeeQueryService.findById(event.employeeId()).map(EmployeeSummary::fullName)
                        .orElse(null);
                notificationService.notifyEmployees(NotificationType.SKILL_DECLARED, List.of(manager),
                        NotificationParams.of("employeeId", event.employeeId(), "employeeName", name,
                                "skillCode", event.skillCode(), "level", event.level()),
                        PENDING_LINK);
            });
        } catch (RuntimeException e) {
            log.warn("Could not notify manager of employee {} about skill {}", event.employeeId(), event.skillCode(), e);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onConfirmed(EmployeeSkillConfirmedEvent event) {
        UUID employeeId = event.employeeId();
        if (Objects.equals(employeeId, event.confirmedByEmployeeId())) {
            return;
        }
        try {
            notificationService.notifyEmployees(NotificationType.SKILL_CONFIRMED, List.of(employeeId),
                    NotificationParams.of("skillCode", event.skillCode(), "selfLevel", event.selfLevel(),
                            "confirmedLevel", event.confirmedLevel(), "note", event.note()),
                    MINE_LINK);
        } catch (RuntimeException e) {
            log.warn("Could not notify employee {} about confirmed skill {}", employeeId, event.skillCode(), e);
        }
    }
}
