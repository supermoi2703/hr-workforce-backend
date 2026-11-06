package com.hrmworkforce.backend.modules.project.dto.response;

import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.enums.ProjectStatus;
import com.hrmworkforce.backend.modules.project.enums.ProjectType;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Chi tiết dự án.
 *
 * @param description null nếu chưa có, hoặc người xem không được xem nội dung dự án
 * @param pm      PM đang giữ, hoặc PM gần nhất nếu dự án đã đóng
 * @param myRole  vai trò của người đang đăng nhập; null nếu không tham gia
 * @param version gửi lại khi sửa
 */
public record ProjectResponse(
        UUID id,
        String code,
        String name,
        String description,
        ProjectType type,
        boolean billable,
        OrgUnitRefResponse ownerDepartment,
        OrgUnitRefResponse office,
        ProjectPersonResponse pm,
        LocalDate startDate,
        LocalDate endDate,
        ProjectStatus status,
        boolean sprintEnabled,
        LocalDate closedOn,
        long memberCount,
        ProjectRole myRole,
        ProjectPermissionsResponse can,
        Long version
) {
}
