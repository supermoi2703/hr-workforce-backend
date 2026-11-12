package com.hrmworkforce.backend.modules.notification.job;

import com.hrmworkforce.backend.modules.contract.dto.ContractSummary;
import com.hrmworkforce.backend.modules.contract.service.ContractQueryService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.service.NotificationParams;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 08:00 hằng ngày: hợp đồng kết thúc trong {@code contract.expiry_warning_days} ngày tới (chưa có hợp đồng nối tiếp,
 * người chưa nghỉ việc) → báo HR văn phòng của nhân viên. Mỗi hợp đồng (theo ngày kết thúc) chỉ báo một lần cho mỗi
 * người nhờ dedup_key, nên lỡ một lần chạy hay chạy lại đều không sao.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ContractExpiryReminderJob {

    static final String EXPIRY_WARNING_DAYS = "contract.expiry_warning_days";
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final ContractQueryService contractQueryService;
    private final EmployeeQueryService employeeQueryService;
    private final OrgQueryService orgQueryService;
    private final PolicySettings policySettings;
    private final NotificationService notificationService;
    private final Clock clock;

    @Scheduled(cron = "${app.notification.contract-expiry-cron:0 0 8 * * *}", zone = "Asia/Ho_Chi_Minh")
    public int run() {
        LocalDate today = LocalDate.now(clock.withZone(ZONE));
        int window = policySettings.getInt(EXPIRY_WARNING_DAYS);
        List<ContractSummary> contracts = contractQueryService.expiringBetween(today, today.plusDays(window));
        if (contracts.isEmpty()) {
            return 0;
        }
        Map<UUID, EmployeeSummary> people = employeeQueryService
                .findByIds(contracts.stream().map(ContractSummary::employeeId).collect(Collectors.toSet()))
                .stream().collect(Collectors.toMap(EmployeeSummary::id, Function.identity()));
        int sent = 0;
        for (ContractSummary contract : contracts) {
            try {
                Set<UUID> hr = orgQueryService.hrOf(contract.employeeId());
                if (hr.isEmpty()) {
                    log.warn("Contract {} expires on {} but office of employee {} has no HR", contract.id(),
                            contract.endDate(), contract.employeeId());
                    continue;
                }
                EmployeeSummary person = people.get(contract.employeeId());
                sent += notificationService.notifyEmployees(NotificationType.CONTRACT_EXPIRING, hr,
                        NotificationParams.of("contractId", contract.id(), "employeeId", contract.employeeId(),
                                "employeeName", person == null ? null : person.fullName(),
                                "contractNumber", contract.contractNumber(), "endDate", contract.endDate()),
                        "/contracts", "CONTRACT_EXPIRING:" + contract.id() + ":" + contract.endDate());
            } catch (RuntimeException e) {
                log.warn("Could not send expiry reminder for contract {}", contract.id(), e);
            }
        }
        if (sent > 0) {
            log.info("Contract expiry reminders: {} notification(s) for {} contract(s)", sent, contracts.size());
        }
        return sent;
    }
}
