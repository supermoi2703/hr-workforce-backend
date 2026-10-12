package com.hrmworkforce.backend.modules.user.enums;

/**
 * Trạng thái tài khoản. Lưu dạng chuỗi (khớp CHECK constraint ck_users_status).
 */
public enum UserStatus {
    /** HR/Admin vừa tạo, chưa kích hoạt (chưa đặt mật khẩu / chưa xác minh email). */
    PENDING,
    /** Đang hoạt động, được phép đăng nhập. */
    ACTIVE,
    /** Bị khóa bởi Admin/HR hoặc do đăng nhập sai nhiều lần. */
    LOCKED,
    /** Vô hiệu hóa vĩnh viễn (ví dụ nhân viên nghỉ việc). Không xóa cứng tài khoản. */
    DISABLED
}
