package com.hrmworkforce.backend.modules.attendance.service;

import com.hrmworkforce.backend.modules.attendance.entity.AttendancePunch;
import com.hrmworkforce.backend.modules.attendance.repository.AttendancePunchRepository;
import com.hrmworkforce.backend.modules.calendar.service.OfficeCalendarService;
import com.hrmworkforce.backend.modules.file.service.FileService;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.policy.service.PolicySettings;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class AttendancePhotoCleanupJob {

    private static final String RETENTION_DAYS = "attendance.photo_retention_days";
    private static final int BATCH_SIZE = 100;

    private final AttendancePunchRepository punches;
    private final FileService files;
    private final OfficeCalendarService calendar;
    private final PolicySettings policies;
    private final TransactionTemplate transactions;
    private final Clock clock;

    @Scheduled(cron = "${app.attendance.photo-cleanup-cron:0 15 3 * * *}", zone = OrgConstants.DEFAULT_TIMEZONE)
    public void clean() {
        Instant now = clock.instant();
        int days = policies.getInt(RETENTION_DAYS, null, LocalDate.ofInstant(now, OrgConstants.BUSINESS_ZONE));
        for (UUID officeId : punches.officesWithPhotos()) {
            ZoneId zone = officeId == null ? OrgConstants.BUSINESS_ZONE
                    : calendar.zoneOf(officeId).orElse(OrgConstants.BUSINESS_ZONE);
            LocalDate today = LocalDate.ofInstant(now, zone);
            LocalDate cutoff = today.minusDays(days);
            UUID afterId = null;
            do {
                UUID cursor = afterId;
                afterId = transactions.execute(tx -> cleanBatch(officeId, today, cutoff, cursor));
            } while (afterId != null);
        }
    }

    private UUID cleanBatch(UUID officeId, LocalDate today, LocalDate cutoff, UUID afterId) {
        List<AttendancePunch> batch = punches.lockPhotosToClean(officeId, today, cutoff, afterId, BATCH_SIZE);
        if (batch.isEmpty()) {
            return null;
        }
        Set<UUID> deleted = files.deleteCheckinPhotos(batch.stream().map(AttendancePunch::getPhotoFileId).toList());
        batch.stream().filter(punch -> deleted.contains(punch.getPhotoFileId()))
                .forEach(punch -> punch.setPhotoFileId(null));
        return batch.size() == BATCH_SIZE ? batch.getLast().getId() : null;
    }
}
