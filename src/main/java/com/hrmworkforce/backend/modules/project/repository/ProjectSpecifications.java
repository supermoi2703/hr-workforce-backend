package com.hrmworkforce.backend.modules.project.repository;

import com.hrmworkforce.backend.modules.project.constant.ProjectConstants;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.ProjectStage;
import com.hrmworkforce.backend.modules.project.enums.ProjectStatus;
import com.hrmworkforce.backend.modules.project.enums.ProjectType;
import jakarta.persistence.criteria.Root;
import jakarta.persistence.criteria.Subquery;
import org.springframework.data.jpa.domain.Specification;

import java.time.LocalDate;
import java.util.Locale;
import java.util.UUID;

/**
 * Điều kiện lọc danh sách dự án; tham số rỗng → {@code null}, nơi gọi bỏ qua.
 */
public final class ProjectSpecifications {

    private ProjectSpecifications() {
    }

    public static Specification<Project> keyword(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        String pattern = "%" + escape(keyword.trim().toLowerCase(Locale.ROOT)) + "%";
        return (root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("code")), pattern, '\\'),
                cb.like(cb.lower(root.get("name")), pattern, '\\'));
    }

    public static Specification<Project> status(ProjectStatus status) {
        return status == null ? null : (root, query, cb) -> cb.equal(root.get("status"), status);
    }

    /** Tình trạng theo ngày so với {@code today} (xem {@link ProjectStage}); null = mọi tình trạng. */
    public static Specification<Project> stage(ProjectStage stage, LocalDate today) {
        if (stage == null) {
            return null;
        }
        LocalDate soon = today.plusDays(ProjectConstants.ENDING_SOON_DAYS);
        return (root, query, cb) -> {
            if (stage == ProjectStage.CLOSED) {
                return cb.equal(root.get("status"), ProjectStatus.CLOSED);
            }
            var active = cb.equal(root.get("status"), ProjectStatus.ACTIVE);
            if (stage == ProjectStage.NOT_STARTED) {
                return cb.and(active, cb.greaterThan(root.get("startDate"), today));
            }
            var started = cb.lessThanOrEqualTo(root.<LocalDate>get("startDate"), today);
            var end = root.<LocalDate>get("endDate");
            return switch (stage) {
                case OVERDUE -> cb.and(active, started, cb.lessThan(end, today));
                case ENDING_SOON -> cb.and(active, started, cb.between(end, today, soon));
                default -> cb.and(active, started, cb.or(cb.isNull(end), cb.greaterThan(end, soon)));
            };
        };
    }

    public static Specification<Project> type(ProjectType type) {
        return type == null ? null : (root, query, cb) -> cb.equal(root.get("type"), type);
    }

    public static Specification<Project> department(UUID departmentId) {
        return departmentId == null ? null : (root, query, cb) -> cb.equal(root.get("ownerDepartmentId"), departmentId);
    }

    public static Specification<Project> office(UUID officeId) {
        return officeId == null ? null : (root, query, cb) -> cb.equal(root.get("officeId"), officeId);
    }

    /** Dự án {@code employeeId} đang hoặc sắp tham gia, với mọi vai trò. */
    public static Specification<Project> participant(UUID employeeId, LocalDate today) {
        return (root, query, cb) -> {
            Subquery<UUID> rows = query.subquery(UUID.class);
            Root<ProjectMember> member = rows.from(ProjectMember.class);
            rows.select(member.get("projectId")).where(
                    cb.equal(member.get("employeeId"), employeeId),
                    cb.or(cb.isNull(member.get("toDate")), cb.greaterThanOrEqualTo(member.get("toDate"), today)));
            return root.get("id").in(rows);
        };
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
