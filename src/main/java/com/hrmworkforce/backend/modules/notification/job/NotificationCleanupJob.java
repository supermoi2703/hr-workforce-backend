package com.hrmworkforce.backend.modules.notification.job;

import com.hrmworkforce.backend.modules.notification.repository.NotificationRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;

/**
 * 03:45 hằng ngày xóa thông báo ĐÃ ĐỌC quá {@code app.notification.read-retention} (mặc định 90 ngày). Chưa đọc thì
 * giữ. Xóa theo lô như AuditCleanupJob.
 */
@Slf4j
@Component
public class NotificationCleanupJob {

    static final int BATCH_SIZE = 10_000;

    private final NotificationRepository repository;
    private final Clock clock;
    private final TransactionTemplate transaction;
    private final Duration retention;

    public NotificationCleanupJob(NotificationRepository repository, Clock clock,
                                  PlatformTransactionManager transactionManager,
                                  @Value("${app.notification.read-retention:90d}") Duration retention) {
        this.repository = repository;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
        this.retention = retention;
    }

    @Scheduled(cron = "${app.notification.cleanup-cron:0 45 3 * * *}", zone = "Asia/Ho_Chi_Minh")
    public int cleanup() {
        Instant cutoff = clock.instant().minus(retention);
        int total = 0;
        int deleted;
        do {
            Integer batch = transaction.execute(status -> repository.deleteReadBefore(cutoff, BATCH_SIZE));
            deleted = batch == null ? 0 : batch;
            total += deleted;
        } while (deleted == BATCH_SIZE);
        if (total > 0) {
            log.info("Notification cleanup: deleted {} read notification(s) older than {}", total, cutoff);
        }
        return total;
    }
}
