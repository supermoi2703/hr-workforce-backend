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
    /** Bước đang chờ được giao lại (metadata: reason, fromUserIds, toUserIds). */
    REASSIGNED,
    /** Yêu cầu kết thúc (metadata.status = APPROVED / REJECTED / WITHDRAWN). */
    COMPLETED
}
