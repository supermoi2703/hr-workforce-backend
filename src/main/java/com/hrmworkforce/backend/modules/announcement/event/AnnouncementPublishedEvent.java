package com.hrmworkforce.backend.modules.announcement.event;

import com.hrmworkforce.backend.modules.announcement.enums.AnnouncementAudience;

import java.util.UUID;

/**
 * Phát đúng một lần khi bài chuyển DRAFT → PUBLISHED, trong cùng transaction với việc đăng. Module thông báo (1.7)
 * nghe để báo cho đúng nhóm người nhận: dùng {@code @TransactionalEventListener(AFTER_COMMIT)} để không gửi cho một
 * bài mà transaction bị hủy. Event mang đủ dữ liệu nên listener không cần đọc lại bài.
 *
 * @param officeId     chỉ có khi audienceType = OFFICE
 * @param departmentId chỉ có khi audienceType = DEPARTMENT
 * @param publishedBy  user id của người đăng (không báo cho chính họ)
 */
public record AnnouncementPublishedEvent(
        UUID announcementId,
        String title,
        AnnouncementAudience audienceType,
        UUID officeId,
        UUID departmentId,
        UUID publishedBy
) {
}
