package com.hrmworkforce.backend.modules.employee.event;

import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;

import java.util.UUID;

/**
 * Trạng thái hồ sơ vừa đổi. Phát trong transaction lưu thay đổi; listener chạy ĐỒNG BỘ, cùng transaction (cùng commit
 * hoặc cùng quay lại). Đang nghe:
 * <ul>
 *     <li>module user: TERMINATED → khóa tài khoản gắn hồ sơ (phiên bị thu hồi, đơn đang chờ tự giao lại);</li>
 *     <li>module approval: ON_LEAVE → giao lại các bước đang chờ người này duyệt.</li>
 * </ul>
 */
public record EmployeeStatusChangedEvent(UUID employeeId, EmployeeStatus from, EmployeeStatus to) {
}
