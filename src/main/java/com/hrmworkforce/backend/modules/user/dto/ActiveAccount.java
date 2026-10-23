package com.hrmworkforce.backend.modules.user.dto;

import java.util.UUID;

/**
 * Tài khoản ACTIVE (dùng để chọn người nhận việc, vd người duyệt).
 *
 * @param employeeId null nếu tài khoản chưa gắn hồ sơ (vd Admin hệ thống)
 */
public record ActiveAccount(UUID userId, UUID employeeId) {
}
