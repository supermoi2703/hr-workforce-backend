package com.hrmworkforce.backend.modules.employee.dto.response;

import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeHistoryGroup;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Một dòng ở tab Lịch sử. Không có IP, thiết bị. actorEmail null = hệ thống. */
public record EmployeeHistoryItem(
        UUID id,
        AuditAction action,
        EmployeeHistoryGroup group,
        String actorEmail,
        String targetLabel,
        Map<String, Object> metadata,
        Instant createdAt
) {
}
