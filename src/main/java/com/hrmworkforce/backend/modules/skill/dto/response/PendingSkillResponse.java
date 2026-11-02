package com.hrmworkforce.backend.modules.skill.dto.response;

import java.util.UUID;

/**
 * Một kỹ năng đang chờ quản lý xác nhận, kèm người khai.
 */
public record PendingSkillResponse(
        UUID employeeId,
        String employeeCode,
        String fullName,
        EmployeeSkillResponse skill
) {
}
