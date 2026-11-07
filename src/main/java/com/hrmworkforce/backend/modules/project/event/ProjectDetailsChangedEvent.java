package com.hrmworkforce.backend.modules.project.event;

import java.util.UUID;

/**
 * Thông tin vận hành của dự án vừa đổi, để thông báo 1.7 báo trưởng phòng chủ quản.
 *
 * @param changedByEmployeeId null nếu Admin chưa gắn hồ sơ
 */
public record ProjectDetailsChangedEvent(
        UUID projectId,
        String projectCode,
        UUID ownerDepartmentId,
        UUID changedByEmployeeId
) {
}
