package com.hrmworkforce.backend.modules.auth.enums;

/**
 * Lý do một phiên đăng nhập (refresh token) bị thu hồi. Lưu dạng chuỗi ở user_sessions.revoked_reason.
 */
public enum SessionRevokeReason {
    /** Bị thay bằng token mới khi refresh (rotation). */
    ROTATED,
    /** Người dùng đăng xuất phiên hiện tại. */
    LOGOUT,
    /** Người dùng đăng xuất khỏi tất cả thiết bị. */
    LOGOUT_ALL,
    /** Token đã xoay vòng bị dùng lại sau thời gian ân hạn → nghi bị đánh cắp, thu hồi cả họ phiên. */
    REUSE_DETECTED,
    /** Vượt quá số phiên tối đa của user → thu hồi phiên cũ nhất. */
    SESSION_LIMIT,
    /** Tài khoản không còn ACTIVE (bị khóa, vô hiệu hóa...). */
    ACCOUNT_INACTIVE,
    /** Admin buộc user đăng xuất khỏi mọi thiết bị. */
    FORCED_BY_ADMIN,
    /** Đổi / đặt lại mật khẩu: thu hồi các phiên (đổi: trừ phiên hiện tại; đặt lại: tất cả). */
    PASSWORD_CHANGED
}
