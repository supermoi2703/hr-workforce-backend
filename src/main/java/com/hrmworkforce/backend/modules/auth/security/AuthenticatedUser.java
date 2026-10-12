package com.hrmworkforce.backend.modules.auth.security;

import java.util.Collections;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Principal của request đã xác thực. Lấy trong controller bằng
 * {@code @AuthenticationPrincipal AuthenticatedUser currentUser}.
 */
public record AuthenticatedUser(UUID userId, String email, Set<String> roles, Set<String> permissions) {

    /** Giữ thứ tự sắp xếp để JSON trả về ổn định; bất biến. */
    public AuthenticatedUser {
        roles = Collections.unmodifiableSortedSet(new TreeSet<>(roles));
        permissions = Collections.unmodifiableSortedSet(new TreeSet<>(permissions));
    }

    public boolean hasRole(String roleCode) {
        return roles.contains(roleCode);
    }

    public boolean hasPermission(String permissionCode) {
        return permissions.contains(permissionCode);
    }
}
