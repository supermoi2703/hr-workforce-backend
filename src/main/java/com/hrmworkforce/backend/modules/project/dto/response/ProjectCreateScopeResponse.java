package com.hrmworkforce.backend.modules.project.dto.response;

import java.util.Set;
import java.util.UUID;

/**
 * Người đang đăng nhập được tạo dự án cho phòng nào; frontend dùng để hiện nút và giới hạn ô chọn phòng.
 *
 * @param allDepartments true = mọi phòng (giám đốc, {@code project:manage})
 * @param departmentIds  các phòng mình đứng đầu; rỗng khi không được tạo
 */
public record ProjectCreateScopeResponse(
        boolean allDepartments,
        Set<UUID> departmentIds
) {
}
