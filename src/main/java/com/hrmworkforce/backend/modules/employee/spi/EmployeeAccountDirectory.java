package com.hrmworkforce.backend.modules.employee.spi;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/**
 * Tài khoản đăng nhập gắn với hồ sơ, để hiện "đã có tài khoản" trong danh sách / chi tiết hồ sơ. Module employee không
 * phụ thuộc module user: user cài đặt interface này (UserEmployeeAccountDirectory).
 */
public interface EmployeeAccountDirectory {

    /** Tài khoản đã cấp, mọi trạng thái. */
    record EmployeeAccount(UUID userId, String status) {
    }

    /** employeeId → tài khoản; hồ sơ chưa có tài khoản thì không có trong map. */
    Map<UUID, EmployeeAccount> accountsOf(Collection<UUID> employeeIds);
}
