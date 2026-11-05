package com.hrmworkforce.backend.modules.user.repository;

import com.hrmworkforce.backend.modules.user.entity.Role;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import jakarta.persistence.criteria.Join;
import org.springframework.data.jpa.domain.Specification;

import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Điều kiện lọc cho danh sách user. Tham số null/rỗng → không lọc theo điều kiện đó.
 */
public final class UserSpecifications {

    private static final char LIKE_ESCAPE = '\\';

    private UserSpecifications() {
    }

    /** Tìm theo email hoặc tên hiển thị, không phân biệt hoa thường. */
    public static Specification<User> keyword(String keyword) {
        if (keyword == null || keyword.isBlank()) {
            return null;
        }
        String pattern = "%" + escapeLike(keyword.trim().toLowerCase(Locale.ROOT)) + "%";
        return (root, query, cb) -> cb.or(
                cb.like(cb.lower(root.get("email")), pattern, LIKE_ESCAPE),
                cb.like(cb.lower(root.get("displayName")), pattern, LIKE_ESCAPE));
    }

    /** Tài khoản gắn hồ sơ của những nhân viên này (lọc phạm vi); tài khoản không có hồ sơ bị loại. */
    public static Specification<User> employeeIdIn(Set<UUID> employeeIds) {
        return (root, query, cb) -> employeeIds.isEmpty() ? cb.disjunction() : root.get("employeeId").in(employeeIds);
    }

    public static Specification<User> status(UserStatus status) {
        return status == null ? null : (root, query, cb) -> cb.equal(root.get("status"), status);
    }

    public static Specification<User> hasRole(String roleCode) {
        if (roleCode == null || roleCode.isBlank()) {
            return null;
        }
        return (root, query, cb) -> {
            Join<User, Role> roles = root.join("roles");
            return cb.equal(roles.get("code"), roleCode.trim());
        };
    }

    /** Escape ký tự đặc biệt của LIKE để người dùng gõ "%" hay "_" không thành wildcard. */
    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
