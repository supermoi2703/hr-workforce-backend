package com.hrmworkforce.backend.modules.notification.listener;

import com.hrmworkforce.backend.modules.announcement.event.AnnouncementPublishedEvent;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import com.hrmworkforce.backend.modules.notification.service.NotificationParams;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import com.hrmworkforce.backend.modules.user.dto.ActiveAccount;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * Bảng tin → thông báo (announcement/README mục 5). Bài vừa đăng báo cho mọi người xem được bài, đúng luật
 * {@code AnnouncementService.isVisible}: toàn công ty, cùng văn phòng, hoặc cùng phòng ban. Không báo người đăng.
 * Chỉ tài khoản đang hoạt động mới nhận; admin không có hồ sơ nhân viên thì không nhận (README mục 6).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AnnouncementNotificationListener {

    private final NotificationService notificationService;
    private final EmployeeQueryService employeeQueryService;
    private final UserDirectoryService userDirectory;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onPublished(AnnouncementPublishedEvent event) {
        try {
            List<UUID> recipients = userDirectory.activeAccountsOfEmployees(audienceOf(event)).stream()
                    .map(ActiveAccount::userId)
                    .filter(userId -> !Objects.equals(userId, event.publishedBy()))
                    .toList();
            notificationService.notifyUsers(NotificationType.ANNOUNCEMENT_PUBLISHED, recipients,
                    NotificationParams.of("announcementId", event.announcementId(), "title", event.title()),
                    link(event.announcementId()));
        } catch (RuntimeException e) {
            log.warn("Could not notify readers of announcement {}", event.announcementId(), e);
        }
    }

    private List<UUID> audienceOf(AnnouncementPublishedEvent event) {
        // Thiếu id đơn vị thì bộ lọc null thành "mọi người": không gửi ai (DB đã có CHECK, đây là chốt thêm).
        boolean missingUnit = switch (event.audienceType()) {
            case COMPANY -> false;
            case OFFICE -> event.officeId() == null;
            case DEPARTMENT -> event.departmentId() == null;
        };
        if (missingUnit) {
            return List.of();
        }
        EmployeeSearchCriteria criteria = switch (event.audienceType()) {
            case COMPANY -> EmployeeSearchCriteria.all();
            case OFFICE -> new EmployeeSearchCriteria(event.officeId(), null, null, null, null);
            case DEPARTMENT -> new EmployeeSearchCriteria(null, event.departmentId(), null, null, null);
        };
        return employeeQueryService.search(criteria, Pageable.unpaged()).map(EmployeeSummary::id).toList();
    }

    static String link(UUID announcementId) {
        return "/announcements/" + announcementId;
    }
}
