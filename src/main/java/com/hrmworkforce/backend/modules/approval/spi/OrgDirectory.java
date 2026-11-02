package com.hrmworkforce.backend.modules.approval.spi;

import java.util.Optional;
import java.util.UUID;

/**
 * Cấp trên trong sơ đồ tổ chức, dùng cho quy tắc DIRECT_MANAGER / DEPARTMENT_HEAD và chuỗi đẩy lên.
 * Bản cài đặt: {@code organization.service.ApprovalOrgDirectory} (Quang) — đọc sơ đồ tổ chức thật qua OrgQueryService,
 * bỏ qua người đang vắng dài (ON_LEAVE, ONBOARDING) và đi tiếp lên cấp trên.
 */
public interface OrgDirectory {

    /**
     * Quản lý trực tiếp (thành viên team → trưởng team; trưởng team / không thuộc team → trưởng phòng;
     * trưởng phòng → giám đốc của Ban Giám đốc).
     */
    Optional<UUID> managerOf(UUID employeeId);

    /** Trưởng phòng ban của nhân viên; rỗng nếu chính họ là trưởng phòng. */
    Optional<UUID> departmentHeadOf(UUID employeeId);
}
