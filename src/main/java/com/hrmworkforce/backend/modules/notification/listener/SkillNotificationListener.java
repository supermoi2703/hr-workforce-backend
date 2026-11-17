package com.hrmworkforce.backend.modules.notification.listener;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.service.NotificationParams;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.skill.event.EmployeeSkillConfirmedEvent;
import com.hrmworkforce.backend.modules.skill.event.EmployeeSkillDeclaredEvent;
import com.hrmworkforce.backend.modules.user.dto.ActiveAccount;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Kỹ năng → thông báo (skill/README). Khai / đổi mức: báo <b>một nhóm</b> người xác nhận được, theo chuỗi dự phòng
 * (HR là dự phòng khi không có trưởng, skill/README mục 3.2):
 * <ol>
 *   <li>quản lý trực tiếp trên sơ đồ tổ chức ({@code managerOf}); có quản lý thì chỉ quản lý nhận, kể cả khi tài khoản
 *       của quản lý đang bị khóa;</li>
 *   <li>không có quản lý (giám đốc, công ty chưa có Ban Giám đốc): HR văn phòng của người đó ({@code hrOf}, có
 *       {@code skill:verify} phạm vi OFFICE);</li>
 *   <li>văn phòng chưa có HR: HR toàn công ty (role {@value #HR_COMPANY_ROLE}, phạm vi ALL).</li>
 * </ol>
 * Không bao giờ báo chính người khai. Xác nhận / chốt mức: báo nhân viên, kèm ghi chú.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SkillNotificationListener {

    static final String PENDING_LINK = "/skills?tab=pending";
    static final String MINE_LINK = "/skills?tab=mine";
    /** Role phụ HR toàn công ty ({@code RoleCodes} chưa có hằng này). */
    static final String HR_COMPANY_ROLE = "HR_COMPANY";

    private final NotificationService notificationService;
    private final OrgQueryService orgQueryService;
    private final EmployeeQueryService employeeQueryService;
    private final UserDirectoryService userDirectory;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onDeclared(EmployeeSkillDeclaredEvent event) {
        try {
            List<UUID> recipients = declaredRecipients(event.employeeId());
            if (recipients.isEmpty()) {
                log.debug("Nobody can verify the skill {} declared by employee {}", event.skillCode(),
                        event.employeeId());
                return;
            }
            String name = employeeQueryService.findById(event.employeeId()).map(EmployeeSummary::fullName)
                    .orElse(null);
            notificationService.notifyUsers(NotificationType.SKILL_DECLARED, recipients,
                    NotificationParams.of("employeeId", event.employeeId(), "employeeName", name,
                            "skillCode", event.skillCode(), "level", event.level()),
                    PENDING_LINK);
        } catch (RuntimeException e) {
            log.warn("Could not notify verifiers of employee {} about skill {}", event.employeeId(), event.skillCode(),
                    e);
        }
    }

    /** Tài khoản (user id) nhận thông báo khai kỹ năng của {@code employeeId}, theo chuỗi dự phòng ở đầu lớp. */
    List<UUID> declaredRecipients(UUID employeeId) {
        Optional<UUID> manager = orgQueryService.managerOf(employeeId);
        if (manager.isPresent()) {
            return accountsOf(Set.of(manager.get()));
        }
        Set<UUID> officeHr = orgQueryService.hrOf(employeeId).stream()
                .filter(hr -> !hr.equals(employeeId))
                .collect(Collectors.toSet());
        List<UUID> recipients = accountsOf(officeHr);
        if (!recipients.isEmpty()) {
            return recipients;
        }
        return userDirectory.activeAccountsWithRole(HR_COMPANY_ROLE).stream()
                .filter(account -> !employeeId.equals(account.employeeId()))
                .map(ActiveAccount::userId)
                .toList();
    }

    private List<UUID> accountsOf(Set<UUID> employeeIds) {
        if (employeeIds.isEmpty()) {
            return List.of();
        }
        return userDirectory.activeAccountsOfEmployees(employeeIds).stream().map(ActiveAccount::userId).toList();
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
