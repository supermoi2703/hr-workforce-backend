package com.hrmworkforce.backend.modules.auth.dto.response;

import com.hrmworkforce.backend.modules.user.enums.UserStatus;

import java.util.Set;
import java.util.UUID;

/**
 * Thông tin người dùng hiện tại, frontend dùng để hiển thị và ẩn/hiện chức năng theo permission.
 *
 * @param employeeId hồ sơ nhân viên gắn với tài khoản (null nếu chưa gắn) — frontend dùng cho trang "của tôi"
 */
public record MeResponse(
        UUID id,
        String email,
        String displayName,
        UserStatus status,
        Set<String> roles,
        Set<String> permissions,
        UUID employeeId
) {
}
