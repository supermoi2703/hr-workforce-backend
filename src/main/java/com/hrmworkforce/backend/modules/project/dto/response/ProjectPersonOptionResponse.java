package com.hrmworkforce.backend.modules.project.dto.response;

import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;

import java.util.UUID;

/**
 * Một dòng của ô chọn người trong khu dự án (chọn PM, người quan sát, người được đề xuất phân bổ). Chỉ cột danh bạ.
 *
 * @param position   null nếu chức vụ không còn trong bảng
 * @param department null nếu phòng ban không còn trong bảng
 * @param avatarUrl  link xem ảnh hồ sơ, có hạn ngắn; null = chưa có ảnh
 */
public record ProjectPersonOptionResponse(
        UUID id,
        String employeeCode,
        String fullName,
        OrgUnitRefResponse position,
        OrgUnitRefResponse department,
        String avatarUrl
) {
}
