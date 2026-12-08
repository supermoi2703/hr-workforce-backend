package com.hrmworkforce.backend.modules.skill.dto.response;

import java.util.UUID;

/**
 * Một kỹ năng đang chờ quản lý xác nhận, kèm người khai.
 *
 * @param avatarUrl link xem ảnh hồ sơ của người khai, có hạn ngắn; null = chưa có ảnh
 */
public record PendingSkillResponse(
        UUID employeeId,
        String employeeCode,
        String fullName,
        EmployeeSkillResponse skill,
        String avatarUrl
) {
}
