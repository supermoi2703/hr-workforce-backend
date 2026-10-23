package com.hrmworkforce.backend.modules.approval.enums;

/** Trạng thái một bước (khớp ck_approval_steps_status). */
public enum StepStatus {
    /** Chưa tới lượt. */
    WAITING,
    IN_PROGRESS,
    APPROVED,
    REJECTED,
    /** Yêu cầu đã kết thúc (bị từ chối / rút) trước khi tới bước này. */
    CANCELLED
}
