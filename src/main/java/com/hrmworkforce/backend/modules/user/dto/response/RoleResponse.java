package com.hrmworkforce.backend.modules.user.dto.response;

import java.util.Set;

/**
 * @param system    role hệ thống (ADMIN, HR, MANAGER, EMPLOYEE): không xóa / đổi mã được
 * @param userCount số user đang giữ role
 */
public record RoleResponse(
        String code,
        String name,
        String description,
        boolean system,
        Set<String> permissionCodes,
        long userCount
) {
}
