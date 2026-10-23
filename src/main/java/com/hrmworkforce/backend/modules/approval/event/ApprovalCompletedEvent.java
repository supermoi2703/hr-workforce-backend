package com.hrmworkforce.backend.modules.approval.event;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;

import java.util.List;
import java.util.UUID;

/**
 * Yêu cầu đã kết thúc (APPROVED / REJECTED / WITHDRAWN): báo cho người tạo và người theo dõi.
 * Chỉ dùng cho thông báo — dữ liệu nghiệp vụ áp ở {@code ApprovalHandler} (cùng transaction).
 */
public record ApprovalCompletedEvent(
        UUID requestId,
        ApprovalType type,
        UUID refId,
        String title,
        ApprovalStatus status,
        UUID requesterUserId,
        List<UUID> watcherUserIds
) {
}
