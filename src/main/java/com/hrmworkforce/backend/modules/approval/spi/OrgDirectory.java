package com.hrmworkforce.backend.modules.approval.spi;

import java.util.Optional;
import java.util.UUID;

/**
 * Cấp trên trong sơ đồ tổ chức, dùng cho quy tắc DIRECT_MANAGER / DEPARTMENT_HEAD và chuỗi đẩy lên.
 * Bản hiện tại là {@link StubOrgDirectory} (luôn rỗng → đẩy lên HR văn phòng). Khi module tổ chức của Quang có
 * {@code OrgQueryService.managerOf / departmentHeadOf}, thêm một implementation gọi sang đó (đánh dấu @Primary
 * hoặc xóa bản stub) — ApprovalService không phải sửa.
 */
public interface OrgDirectory {

    /** Quản lý trực tiếp (thành viên team → trưởng team; trưởng team / không thuộc team → trưởng phòng). */
    Optional<UUID> managerOf(UUID employeeId);

    /** Trưởng phòng ban của nhân viên; rỗng nếu chính họ là trưởng phòng. */
    Optional<UUID> departmentHeadOf(UUID employeeId);
}
