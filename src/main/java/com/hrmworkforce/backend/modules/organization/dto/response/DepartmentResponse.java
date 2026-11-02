package com.hrmworkforce.backend.modules.organization.dto.response;

import java.util.UUID;

/**
 * @param headEmployeeId employees.id của trưởng phòng, null nếu chưa gán
 * @param executive      true = Ban Giám đốc
 * @param active         false = đã ngừng dùng
 */
public record DepartmentResponse(
        UUID id,
        String code,
        String name,
        UUID headEmployeeId,
        boolean executive,
        boolean active
) {
}
