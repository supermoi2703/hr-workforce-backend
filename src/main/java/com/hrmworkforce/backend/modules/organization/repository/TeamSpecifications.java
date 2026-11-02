package com.hrmworkforce.backend.modules.organization.repository;

import com.hrmworkforce.backend.modules.organization.entity.Team;
import org.springframework.data.jpa.domain.Specification;

import java.util.UUID;

/**
 * Điều kiện lọc team. Tham số null → không lọc theo điều kiện đó.
 */
public final class TeamSpecifications {

    private TeamSpecifications() {
    }

    public static Specification<Team> departmentId(UUID departmentId) {
        return departmentId == null ? null
                : (root, query, cb) -> cb.equal(root.get("department").get("id"), departmentId);
    }

    public static Specification<Team> activeOnly() {
        return (root, query, cb) -> cb.isTrue(root.get("active"));
    }
}
