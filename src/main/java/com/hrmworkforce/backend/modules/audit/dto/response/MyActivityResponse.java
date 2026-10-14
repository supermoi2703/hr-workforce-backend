package com.hrmworkforce.backend.modules.audit.dto.response;

import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditOutcome;

import java.time.Instant;

/**
 * Một dòng "hoạt động của tôi" (GET /api/auth/activity). Cố ý KHÔNG có người thực hiện và metadata:
 * người dùng thấy "tài khoản bị khóa lúc X" nhưng không thấy Admin nào khóa.
 */
public record MyActivityResponse(
        AuditAction action,
        AuditOutcome outcome,
        String ipAddress,
        String userAgent,
        Instant createdAt
) {
}
