package com.hrmworkforce.backend.modules.approval.enums;

/** Trạng thái yêu cầu (khớp ck_approval_requests_status). Chỉ PENDING mới đổi được. */
public enum ApprovalStatus {
    PENDING,
    APPROVED,
    REJECTED,
    /** Người tạo (hoặc module gốc) rút khi chưa duyệt xong. */
    WITHDRAWN
}
