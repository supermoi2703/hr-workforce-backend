package com.hrmworkforce.backend.modules.audit.enums;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

import static com.hrmworkforce.backend.modules.audit.enums.AuditCategory.ACCOUNT;
import static com.hrmworkforce.backend.modules.audit.enums.AuditCategory.ADMINISTRATION;
import static com.hrmworkforce.backend.modules.audit.enums.AuditCategory.AUTHENTICATION;

/**
 * Danh mục hành động được audit. Module mới thêm action của mình vào đây (kèm nhóm).
 * {@code selfVisible}: người dùng thấy action này trong "hoạt động của tôi" (GET /api/auth/activity).
 */
@Getter
@RequiredArgsConstructor
public enum AuditAction {

    // ===== Đăng nhập / phiên =====
    LOGIN_SUCCESS(AUTHENTICATION, true),
    LOGIN_FAILED(AUTHENTICATION, true),
    LOGIN_LOCKED_OUT(AUTHENTICATION, true),
    LOGOUT(AUTHENTICATION, true),
    LOGOUT_ALL(AUTHENTICATION, true),
    SESSION_REVOKED(AUTHENTICATION, true),
    SESSIONS_REVOKED_BY_ADMIN(AUTHENTICATION, true),
    REFRESH_TOKEN_REUSE_DETECTED(AUTHENTICATION, true),

    // ===== Kích hoạt / mật khẩu =====
    ACCOUNT_ACTIVATED(ACCOUNT, true),
    ACTIVATION_CODE_RESENT(ACCOUNT, false),
    GOOGLE_LINKED(ACCOUNT, true),
    PASSWORD_RESET_REQUESTED(ACCOUNT, true),
    PASSWORD_RESET(ACCOUNT, true),
    PASSWORD_CHANGED(ACCOUNT, true),
    PASSWORD_CHANGE_FAILED(ACCOUNT, true),

    // ===== Quản trị tài khoản =====
    USER_CREATED(ADMINISTRATION, false),
    USER_UPDATED(ADMINISTRATION, false),
    USER_LOCKED(ADMINISTRATION, true),
    USER_UNLOCKED(ADMINISTRATION, true),
    USER_DISABLED(ADMINISTRATION, true),
    USER_ENABLED(ADMINISTRATION, true),
    USER_ROLES_CHANGED(ADMINISTRATION, true),

    // ===== Quản trị role =====
    ROLE_CREATED(ADMINISTRATION, false),
    ROLE_UPDATED(ADMINISTRATION, false),
    ROLE_DELETED(ADMINISTRATION, false),

    // ===== Chính sách =====
    POLICY_UPDATED(ADMINISTRATION, false),
    POLICY_VALUE_DELETED(ADMINISTRATION, false);

    private final AuditCategory category;
    private final boolean selfVisible;
}
