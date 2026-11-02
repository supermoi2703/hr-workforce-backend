package com.hrmworkforce.backend.modules.organization.dto.response;

import java.util.UUID;

/**
 * Văn phòng kèm số người, cho chế độ xem cây tổ chức theo văn phòng.
 *
 * @param employeeCount số người đang làm việc ở văn phòng
 */
public record OrgChartOfficeResponse(
        UUID id,
        String code,
        String name,
        String city,
        long employeeCount
) {
}
