package com.hrmworkforce.backend.modules.approval.enums;

/** Một mốc trên dòng thời gian (khớp ck_approval_history_action). */
public enum HistoryAction {
    SUBMITTED,
    STEP_STARTED,
    ESCALATED,
    APPROVED,
    REJECTED,
    STEP_COMPLETED,
    WITHDRAWN,
    /** Yêu cầu kết thúc (metadata.status = APPROVED / REJECTED / WITHDRAWN). */
    COMPLETED
}
