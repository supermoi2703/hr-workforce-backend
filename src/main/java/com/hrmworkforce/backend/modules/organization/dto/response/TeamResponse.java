package com.hrmworkforce.backend.modules.organization.dto.response;

import java.util.UUID;

/**
 * @param leadEmployeeId employees.id của trưởng team, null nếu chưa gán
 * @param active         false = đã ngừng dùng
 */
public record TeamResponse(
        UUID id,
        String code,
        String name,
        UUID departmentId,
        String departmentCode,
        String departmentName,
        UUID leadEmployeeId,
        boolean active
) {
}
