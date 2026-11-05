package com.hrmworkforce.backend.modules.approval.event;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.enums.ReassignReason;

import java.util.List;
import java.util.UUID;

/**
 * Bước đang chờ vừa được giao lại cho người khác (người cũ bị khóa tài khoản / thôi làm trưởng đơn vị): báo cho người
 * mới. Nghe như {@link ApprovalStepStartedEvent} ({@code @TransactionalEventListener(AFTER_COMMIT)} + {@code @Async}).
 *
 * @param addedUserIds người mới phải quyết định ở bước này
 */
public record ApprovalReassignedEvent(
        UUID requestId,
        ApprovalType type,
        UUID refId,
        String title,
        int stepNo,
        ReassignReason reason,
        List<UUID> addedUserIds
) {
}
