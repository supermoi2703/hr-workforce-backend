package com.hrmworkforce.backend.modules.approval.enums;

/** Quyết định của một người duyệt (khớp ck_approval_step_approvers_decision). */
public enum ApproverDecision {
    PENDING,
    APPROVED,
    REJECTED,
    /** Bước đã xong (ANY / có người khác thay) hoặc yêu cầu đã kết thúc: không cần người này quyết định nữa. */
    NOT_REQUIRED
}
