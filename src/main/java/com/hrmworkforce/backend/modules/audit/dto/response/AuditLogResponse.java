package com.hrmworkforce.backend.modules.audit.dto.response;

import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditCategory;
import com.hrmworkforce.backend.modules.audit.enums.AuditOutcome;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Một dòng audit cho Admin (GET /api/audit-logs). */
public record AuditLogResponse(
        UUID id,
        AuditAction action,
        AuditCategory category,
        AuditOutcome outcome,
        Actor actor,
        Target target,
        String ipAddress,
        String userAgent,
        Map<String, Object> metadata,
        Instant createdAt
) {

    public record Actor(UUID id, String email) {
    }

    public record Target(AuditTargetType type, String id, String label) {
    }
}
