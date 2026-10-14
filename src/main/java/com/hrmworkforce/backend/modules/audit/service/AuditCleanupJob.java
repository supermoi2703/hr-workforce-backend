package com.hrmworkforce.backend.modules.audit.service;

import com.hrmworkforce.backend.modules.audit.config.AuditProperties;
import com.hrmworkforce.backend.modules.audit.enums.AuditCategory;
import com.hrmworkforce.backend.modules.audit.repository.AuditLogRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;

/**
 * 03:30 hằng ngày xóa audit log quá hạn theo nhóm (app.audit.retention.*).
 * Xóa theo lô, mỗi lô một transaction ngắn: không khóa bảng lâu, autovacuum dọn kịp.
 */
@Slf4j
@Component
public class AuditCleanupJob {

    static final int BATCH_SIZE = 10_000;

    private final AuditLogRepository repository;
    private final AuditProperties properties;
    private final Clock clock;
    private final TransactionTemplate transaction;

    public AuditCleanupJob(AuditLogRepository repository, AuditProperties properties, Clock clock,
                           PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.properties = properties;
        this.clock = clock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @Scheduled(cron = "${app.audit.cleanup-cron:0 30 3 * * *}")
    public int cleanup() {
        int total = 0;
        for (AuditCategory category : AuditCategory.values()) {
            Instant cutoff = clock.instant().minus(properties.retention().of(category));
            int deleted;
            int categoryTotal = 0;
            do {
                Integer batch = transaction.execute(status ->
                        repository.deleteBatchOlderThan(category.name(), cutoff, BATCH_SIZE));
                deleted = batch == null ? 0 : batch;
                categoryTotal += deleted;
            } while (deleted == BATCH_SIZE);
            log.info("Audit cleanup: deleted {} {} entries older than {}", categoryTotal, category, cutoff);
            total += categoryTotal;
        }
        return total;
    }
}
