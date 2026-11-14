package com.hrmworkforce.backend.modules.notification.job;

import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.service.NotificationParams;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetQueryService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;

/*
 08:00 hằng ngày: duyệt N ngày gần nhất tính từ hôm qua lùi về trước (N = app.notification.missing-checkout-lookback-days,
 mặc định 7, khớp hạn giải trình 7 ngày). Ai còn dòng công chưa kết thúc (quên check-out) ở ngày nào thì được nhắc về ngày đó,
 nên sáng thứ Hai vẫn nhắc được thứ Sáu. Mỗi người chỉ nhận một lần cho mỗi ngày nhờ dedup_key, nên chạy lại không sao.
 Hôm nay và tương lai không nhắc; ngày cũ hơn N ngày không nhắc.
 */
@Slf4j
@Component
public class MissingCheckoutReminderJob {

    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final TimesheetQueryService timesheetQueryService;
    private final NotificationService notificationService;
    private final Clock clock;
    private final int lookbackDays;

    public MissingCheckoutReminderJob(TimesheetQueryService timesheetQueryService,
                                      NotificationService notificationService, Clock clock,
                                      @Value("${app.notification.missing-checkout-lookback-days:7}") int lookbackDays) {
        this.timesheetQueryService = timesheetQueryService;
        this.notificationService = notificationService;
        this.clock = clock;
        this.lookbackDays = Math.max(1, lookbackDays);
    }

    @Scheduled(cron = "${app.notification.missing-checkout-cron:0 0 8 * * *}", zone = "Asia/Ho_Chi_Minh")
    public int run() {
        LocalDate yesterday = LocalDate.now(clock.withZone(ZONE)).minusDays(1);
        int total = 0;
        for (int i = 0; i < lookbackDays; i++) {
            LocalDate day = yesterday.minusDays(i);
            List<UUID> employeeIds = timesheetQueryService.missingCheckouts(day);
            if (employeeIds.isEmpty()) {
                continue;
            }
            int sent = notificationService.notifyEmployees(NotificationType.MISSING_CHECKOUT, employeeIds,
                    NotificationParams.of("workDate", day), "/timesheets", "MISSING_CHECKOUT:" + day);
            if (sent > 0) {
                log.info("Missing check-out reminders for {}: {} notification(s)", day, sent);
            }
            total += sent;
        }
        return total;
    }
}
