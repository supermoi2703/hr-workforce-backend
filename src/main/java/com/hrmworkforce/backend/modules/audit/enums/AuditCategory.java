package com.hrmworkforce.backend.modules.audit.enums;

/**
 * Nhóm sự kiện — quyết định thời gian giữ (app.audit.retention.*).
 */
public enum AuditCategory {
    /** Đăng nhập / đăng xuất / phiên — nhiều dòng nhất, giữ ngắn hơn (mặc định 180 ngày). */
    AUTHENTICATION,
    /** Kích hoạt, mật khẩu, liên kết Google (mặc định 365 ngày). */
    ACCOUNT,
    /** Hành động quản trị tài khoản / role (mặc định 365 ngày). */
    ADMINISTRATION,
    /** Kết quả các luồng nghiệp vụ: gửi / duyệt / từ chối / rút yêu cầu (mặc định 365 ngày). */
    WORKFLOW
}
