package com.hrmworkforce.backend.modules.approval.enums;

/** Vì sao bước đang chờ được giao lại (metadata.reason của mốc REASSIGNED). */
public enum ReassignReason {
    /** Tài khoản người duyệt bị khóa / vô hiệu hóa. */
    ACCOUNT_REVOKED,
    /** Người duyệt thôi làm trưởng phòng / trưởng team. */
    UNIT_HEAD_CHANGED,
    /** Hồ sơ người duyệt chuyển sang vắng dài (ON_LEAVE). */
    EMPLOYEE_UNAVAILABLE
}
