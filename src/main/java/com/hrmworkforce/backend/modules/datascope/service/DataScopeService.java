package com.hrmworkforce.backend.modules.datascope.service;

import com.hrmworkforce.backend.common.security.DataScope;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Phạm vi dữ liệu của người đang đăng nhập với một permission (06 A2). HỢP ĐỒNG dùng chung, bản cài đặt:
 * {@link OrgDataScopeService} (phạm vi theo cột roles.data_scope, TEAM / OFFICE theo sơ đồ tổ chức).
 * <p>
 * Cách dùng ở module nghiệp vụ (bảng có cột employee_id) — xem README module datascope:
 * <pre>
 * Optional&lt;Set&lt;UUID&gt;&gt; visible = dataScopeService.visibleEmployeeIds("leave:read");
 * // Optional.empty() → xem tất cả; Set rỗng → không thấy gì; còn lại → WHERE employee_id IN (...)
 * </pre>
 * Không có permission thì {@link #scopeOf} rỗng và mọi tập đều rỗng — controller vẫn nên chặn bằng
 * {@code @PreAuthorize} để trả 403 rõ ràng.
 */
public interface DataScopeService {

    /** Phạm vi rộng nhất trong các role của người dùng có cấp permission này; rỗng nếu không role nào có. */
    Optional<DataScope> scopeOf(String permission);

    /**
     * @return {@code Optional.empty()} = xem TẤT CẢ; Set rỗng = không thấy gì; ngược lại = tập employeeId được xem
     */
    Optional<Set<UUID>> visibleEmployeeIds(String permission);

    // Chỉ tính phạm vi của các vai trò được phép làm nghiệp vụ này.
    Optional<Set<UUID>> visibleEmployeeIds(String permission, Set<String> eligibleRoles);

    boolean canAccessEmployee(String permission, UUID employeeId);

    /** @throws com.hrmworkforce.backend.common.exception.BusinessException FORBIDDEN nếu không được xem */
    void requireAccess(String permission, UUID employeeId);
}
