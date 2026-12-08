package com.hrmworkforce.backend.modules.project.dto.response;

import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.enums.ProjectStatus;
import com.hrmworkforce.backend.modules.project.enums.ProjectType;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Một dòng trong danh sách dự án.
 *
 * @param memberCount số người chưa rời dự án
 * @param myRole      vai trò của người đang đăng nhập; null nếu không tham gia
 * @param taskSummary tiến độ việc; null nếu người xem không được xem số liệu việc của dự án (cùng quyền tab Tổng quan)
 */
public record ProjectListItemResponse(
        UUID id,
        String code,
        String name,
        ProjectType type,
        boolean billable,
        OrgUnitRefResponse ownerDepartment,
        OrgUnitRefResponse office,
        ProjectPersonResponse pm,
        LocalDate startDate,
        LocalDate endDate,
        ProjectStatus status,
        boolean sprintEnabled,
        long memberCount,
        ProjectRole myRole,
        ProjectTaskSummaryResponse taskSummary
) {
}
