package com.hrmworkforce.backend.modules.user.dto.response;

import com.hrmworkforce.backend.common.security.DataScope;

import java.util.Set;

/**
 * @param system    role hệ thống (ADMIN, HR, MANAGER, EMPLOYEE): không xóa / đổi mã được
 * @param dataScope phạm vi dữ liệu của role: SELF / TEAM / OFFICE / ALL
 * @param userCount số user đang giữ role
 */
public record RoleResponse(
        String code,
        String name,
        String description,
        boolean system,
        DataScope dataScope,
        Set<String> permissionCodes,
        long userCount
) {
}
