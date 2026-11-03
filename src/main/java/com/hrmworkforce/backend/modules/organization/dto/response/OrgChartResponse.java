package com.hrmworkforce.backend.modules.organization.dto.response;

import java.util.List;

/**
 * Cây tổ chức theo trục chuyên môn: phòng ban → team.
 *
 * @param employeeCount số người đang làm việc (của văn phòng nếu lọc)
 * @param departments   phòng ban đang dùng: Ban Giám đốc trước, còn lại theo mã
 */
public record OrgChartResponse(
        long employeeCount,
        List<OrgChartDepartmentResponse> departments
) {
}
