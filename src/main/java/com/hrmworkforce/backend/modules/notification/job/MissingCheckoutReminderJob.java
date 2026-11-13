package com.hrmworkforce.backend.modules.notification.job;

import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.service.NotificationParams;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetQueryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/*
 08:00 hằng ngày: ai hôm qua còn dòng công chưa kết thúc (quên check-out) thì được nhắc một lần.
 Mỗi người chỉ nhận một lần cho mỗi ngày nhờ dedup_key, nên lỡ một lần chạy hay chạy lại đều không sao.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MissingCheckoutReminderJob {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final TimesheetQueryService timesheetQueryService;
    private final NotificationService notificationService;
    private final Clock clock;

    @Scheduled(cron = "${app.notification.missing-checkout-cron:0 0 8 * * *}", zone = "Asia/Ho_Chi_Minh")
    public int run() {
        LocalDate yesterday = LocalDate.now(clock.withZone(ZONE)).minusDays(1);
        List<UUID> employeeIds = timesheetQueryService.missingCheckouts(yesterday);
        if (employeeIds.isEmpty()) {
            return 0;
        }
        int sent = notificationService.notifyEmployees(NotificationType.MISSING_CHECKOUT, employeeIds,
                NotificationParams.of("workDate", yesterday), "/timesheets", "MISSING_CHECKOUT:" + yesterday);
        if (sent > 0) {
            log.info("Missing check-out reminders for {}: {} notification(s)", yesterday, sent);
        }
        return sent;
    }
}
