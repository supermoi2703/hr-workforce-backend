package com.hrmworkforce.backend.common.security;

import java.util.Collections;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Principal của request đã xác thực. Lấy trong controller bằng
 * {@code @AuthenticationPrincipal AuthenticatedUser currentUser}, hoặc ở service qua {@link CurrentUserProvider}.
 *
 * @param employeeId hồ sơ nhân viên gắn với tài khoản; null nếu chưa gắn (vd Admin hệ thống)
 */
public record AuthenticatedUser(UUID userId, String email, Set<String> roles, Set<String> permissions,
                                UUID employeeId) {

    /** Giữ thứ tự sắp xếp để JSON trả về ổn định; bất biến. */
    public AuthenticatedUser {
        roles = Collections.unmodifiableSortedSet(new TreeSet<>(roles));
        permissions = Collections.unmodifiableSortedSet(new TreeSet<>(permissions));
    }

    /** Tài khoản không gắn hồ sơ nhân viên. */
    public AuthenticatedUser(UUID userId, String email, Set<String> roles, Set<String> permissions) {
        this(userId, email, roles, permissions, null);
    }

    public Optional<UUID> employee() {
        return Optional.ofNullable(employeeId);
    }

    public boolean hasRole(String roleCode) {
        return roles.contains(roleCode);
    }

    public boolean hasPermission(String permissionCode) {
        return permissions.contains(permissionCode);
    }
}
