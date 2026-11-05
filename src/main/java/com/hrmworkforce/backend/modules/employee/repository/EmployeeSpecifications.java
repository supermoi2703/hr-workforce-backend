package com.hrmworkforce.backend.modules.employee.repository;

import com.hrmworkforce.backend.modules.employee.entity.Employee;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import org.springframework.data.jpa.domain.Specification;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** Điều kiện lọc nhân viên. Tham số null/rỗng → không lọc theo điều kiện đó. */
public final class EmployeeSpecifications {

    private static final char LIKE_ESCAPE = '\\';

    private EmployeeSpecifications() {
    }

    public static Specification<Employee> officeId(UUID officeId) {
        return officeId == null ? null : (root, query, cb) -> cb.equal(root.get("officeId"), officeId);
    }

    public static Specification<Employee> departmentId(UUID departmentId) {
        return departmentId == null ? null : (root, query, cb) -> cb.equal(root.get("departmentId"), departmentId);
    }

    public static Specification<Employee> teamId(UUID teamId) {
        return teamId == null ? null : (root, query, cb) -> cb.equal(root.get("teamId"), teamId);
    }

    public static Specification<Employee> status(EmployeeStatus status) {
        return status == null ? null : (root, query, cb) -> cb.equal(root.get("status"), status);
    }

    /** Chỉ những nhân viên này (lọc theo phạm vi dữ liệu). Tập rỗng thì không khớp ai. */
    public static Specification<Employee> idIn(Set<UUID> ids) {
        return (root, query, cb) -> ids.isEmpty() ? cb.disjunction() : root.get("id").in(ids);
    }

    /** Mã nhân viên hoặc họ tên chứa từ khóa, không phân biệt hoa thường. */
    public static Specification<Employee> keyword(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        String pattern = "%" + escapeLike(keyword.trim().toLowerCase(Locale.ROOT)) + "%";
        return (root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("employeeCode")), pattern, LIKE_ESCAPE),
                cb.like(cb.lower(root.get("fullName")), pattern, LIKE_ESCAPE));
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
