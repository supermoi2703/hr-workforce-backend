package com.hrmworkforce.backend.modules.approval.spi;

import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;

import java.util.UUID;

/**
 * Kết quả cuối của một yêu cầu, truyền cho {@link ApprovalHandler}.
 *
 * @param refId         id bản ghi ở module gốc
 * @param decidedByUserId người duyệt cuối / người từ chối / người rút; null nếu module gốc tự rút
 * @param comment       ghi chú của quyết định cuối (lý do từ chối / rút)
 */
public record ApprovalOutcome(
        UUID requestId,
        ApprovalType type,
        UUID refId,
        ApprovalStatus status,
        UUID requesterUserId,
        UUID requesterEmployeeId,
        UUID decidedByUserId,
        String comment
) {
}
