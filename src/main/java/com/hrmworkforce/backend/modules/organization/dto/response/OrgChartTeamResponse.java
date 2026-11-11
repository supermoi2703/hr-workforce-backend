package com.hrmworkforce.backend.modules.organization.dto.response;

import java.util.UUID;

/**
 * Team trên cây tổ chức.
 *
 * @param lead          trưởng team còn hợp lệ; null = chỗ trống (chưa gán, đã nghỉ việc hoặc không còn trong team)
 * @param employeeCount số người đang làm việc trong team, gồm cả trưởng team (của văn phòng nếu lọc); null nếu
 *                      {@code restricted}
 * @param restricted    true = người xem không thấy hết người của team: {@code lead} và {@code employeeCount} là null
 *                      (không có nghĩa là team chưa có trưởng)
 */
public record OrgChartTeamResponse(
        UUID id,
        String code,
        String name,
        OrgChartPersonResponse lead,
        Long employeeCount,
        boolean restricted
) {
}
