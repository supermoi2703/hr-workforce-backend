package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.service.NotificationParams;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.timesheet.event.TimesheetDisputeEvent;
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
import java.util.UUID;

// Giao dịch riêng sau commit để lỗi thông báo không ảnh hưởng việc gửi hoặc trả lời thắc mắc.
@Slf4j
@Component
@RequiredArgsConstructor
public class TimesheetDisputeNotificationListener {

    private static final String COMPANY_HR_ROLE = "HR_COMPANY";

    private final OrgQueryService organization;
    private final UserDirectoryService users;
    private final EmployeeQueryService employees;
    private final NotificationService notifications;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onSent(TimesheetDisputeEvent.Sent event) {
        try {
            List<UUID> recipients = excludingSender(users.activeAccountsOfEmployees(
                    organization.hrOf(event.employeeId())), event.senderUserId());
            if (recipients.isEmpty()) {
                recipients = excludingSender(users.activeAccountsWithRole(COMPANY_HR_ROLE), event.senderUserId());
            }
            if (recipients.isEmpty()) {
                return;
            }
            String name = employees.findById(event.employeeId()).map(EmployeeSummary::fullName).orElse(null);
            String month = event.month().toString();
            notifications.notifyUsers(NotificationType.TIMESHEET_DISPUTE_SENT, recipients,
                    NotificationParams.of("employeeName", name, "month", month), "/timesheets/periods?month=" + month,
                    "timesheet-dispute-sent:" + event.disputeId() + ":" + event.sentAt());
        } catch (RuntimeException e) {
            log.warn("Could not notify HR about timesheet dispute {}", event.disputeId(), e);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onHandled(TimesheetDisputeEvent.Handled event) {
        try {
            String month = event.month().toString();
            notifications.notifyEmployees(NotificationType.TIMESHEET_DISPUTE_HANDLED, List.of(event.employeeId()),
                    NotificationParams.of("month", month), "/timesheets?month=" + month,
                    "timesheet-dispute-handled:" + event.disputeId() + ":" + event.handledAt());
        } catch (RuntimeException e) {
            log.warn("Could not notify employee about handled timesheet dispute {}", event.disputeId(), e);
        }
    }

    private static List<UUID> excludingSender(List<ActiveAccount> accounts, UUID senderUserId) {
        return accounts.stream().map(ActiveAccount::userId).filter(id -> !id.equals(senderUserId)).toList();
    }
}
