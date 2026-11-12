package com.hrmworkforce.backend.modules.approval.event;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;

import java.util.List;
import java.util.UUID;

/**
 * Yêu cầu đã kết thúc (APPROVED / REJECTED / WITHDRAWN): báo cho người tạo và người theo dõi.
 * Chỉ dùng cho thông báo — dữ liệu nghiệp vụ áp ở {@code ApprovalHandler} (cùng transaction).
 *
 * @param actorUserId người ra quyết định cuối / người rút; {@code null} = hệ thống (vd module tự rút khi không có ai
 *                    đăng nhập). Module thông báo dùng để không báo cho chính người vừa rút đơn của mình.
 * @param comment     ghi chú của quyết định cuối (lý do từ chối / rút); có thể {@code null}
 */
public record ApprovalCompletedEvent(
        UUID requestId,
        ApprovalType type,
        UUID refId,
        String title,
        ApprovalStatus status,
        UUID requesterUserId,
        List<UUID> watcherUserIds,
        UUID actorUserId,
        String comment
) {
}
