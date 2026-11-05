package com.hrmworkforce.backend.modules.approval.mapper;

import java.util.Map;
import java.util.UUID;

/**
 * Tên tra trước một lần cho cả trang / cả chi tiết, để mapper không truy vấn theo từng dòng.
 *
 * @param users     user id → tên hiển thị tài khoản (người tạo, người duyệt, người thực hiện)
 * @param employees employee id → họ tên nhân viên (người được đề xuất, chỉ khi khác người tạo)
 */
public record ApprovalNames(Map<UUID, String> users, Map<UUID, String> employees) {

    public static final ApprovalNames EMPTY = new ApprovalNames(Map.of(), Map.of());

    /** Map.of() không nhận key null: id null (hệ thống) → không có tên. */
    public String user(UUID userId) {
        return userId == null ? null : users.get(userId);
    }

    public String employee(UUID employeeId) {
        return employeeId == null ? null : employees.get(employeeId);
    }
}
