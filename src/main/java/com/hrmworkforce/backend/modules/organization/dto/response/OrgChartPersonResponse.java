package com.hrmworkforce.backend.modules.organization.dto.response;

import java.util.UUID;

/**
 * Một người đứng đầu đơn vị trên cây tổ chức (trưởng phòng, trưởng team).
 *
 * @param id employees.id
 */
public record OrgChartPersonResponse(
        UUID id,
        String employeeCode,
        String fullName
) {
}
