package com.hrmworkforce.backend.modules.employee.event;

import java.util.UUID;

/**
 * Email công việc vừa đổi (đã chuẩn hóa chữ thường). Module user nghe ĐỒNG BỘ, cùng transaction, để đổi email tài
 * khoản gắn hồ sơ; email đã thuộc tài khoản khác thì ném lỗi và cả lần sửa hồ sơ quay lại.
 */
public record EmployeeWorkEmailChangedEvent(UUID employeeId, String previousEmail, String newEmail) {
}
