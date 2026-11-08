package com.hrmworkforce.backend.modules.audit.repository;

import com.hrmworkforce.backend.modules.audit.entity.AuditLog;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditOutcome;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import org.springframework.data.jpa.domain.Specification;

import java.time.Instant;
import java.util.Collection;
import java.util.UUID;

/**
 * Điều kiện lọc audit log. Tham số null → không lọc theo điều kiện đó.
 */
public final class AuditLogSpecifications {

    private AuditLogSpecifications() {
    }

    public static Specification<AuditLog> action(AuditAction action) {
        return action == null ? null : (root, query, cb) -> cb.equal(root.get("action"), action);
    }

    public static Specification<AuditLog> actionIn(Collection<AuditAction> actions) {
        return (root, query, cb) -> root.get("action").in(actions);
    }

    public static Specification<AuditLog> outcome(AuditOutcome outcome) {
        return outcome == null ? null : (root, query, cb) -> cb.equal(root.get("outcome"), outcome);
    }

    public static Specification<AuditLog> actorId(UUID actorId) {
        return actorId == null ? null : (root, query, cb) -> cb.equal(root.get("actorId"), actorId);
    }

    public static Specification<AuditLog> subjectEmployeeId(UUID employeeId) {
        return (root, query, cb) -> cb.equal(root.get("subjectEmployeeId"), employeeId);
    }

    public static Specification<AuditLog> targetType(AuditTargetType targetType) {
        return targetType == null ? null : (root, query, cb) -> cb.equal(root.get("targetType"), targetType);
    }

    public static Specification<AuditLog> targetId(String targetId) {
        return targetId == null || targetId.isBlank()
                ? null : (root, query, cb) -> cb.equal(root.get("targetId"), targetId.trim());
    }

    /** Từ thời điểm này (bao gồm). */
    public static Specification<AuditLog> from(Instant from) {
        return from == null ? null : (root, query, cb) -> cb.greaterThanOrEqualTo(root.get("createdAt"), from);
    }

    /** Tới thời điểm này (không bao gồm). */
    public static Specification<AuditLog> to(Instant to) {
        return to == null ? null : (root, query, cb) -> cb.lessThan(root.get("createdAt"), to);
    }
}
