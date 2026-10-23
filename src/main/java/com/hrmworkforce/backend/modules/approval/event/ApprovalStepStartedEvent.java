package com.hrmworkforce.backend.modules.approval.event;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;

import java.util.List;
import java.util.UUID;

/**
 * Một bước vừa bắt đầu: báo cho người duyệt. Nghe bằng {@code @TransactionalEventListener(AFTER_COMMIT)} +
 * {@code @Async} (gửi thông báo / email không được làm chậm hay làm hỏng lần duyệt).
 *
 * @param approverUserIds người còn phải quyết định ở bước này
 */
public record ApprovalStepStartedEvent(
        UUID requestId,
        ApprovalType type,
        UUID refId,
        String title,
        int stepNo,
        List<UUID> approverUserIds
) {
}
