package com.hrmworkforce.backend.modules.approval.enums;

/** Vì sao người này nằm trong bước (khớp ck_approval_step_approvers_assignment). Hiện ở dòng thời gian. */
public enum ApproverAssignment {
    /** Tìm theo quy tắc của bước. */
    RULE,
    /** Người tạo nằm trong bước → thay bằng cấp trên (không tự duyệt). */
    ESCALATED_REQUESTER_IS_APPROVER,
    /** Người được đề xuất nằm trong bước (vd HR được điều chuyển, bước OFFICE_HR) → thay bằng cấp trên. */
    ESCALATED_SUBJECT_IS_APPROVER,
    /** Quy tắc không tìm được ai → đẩy lên cấp trên. */
    ESCALATED_NO_APPROVER,
    /** Module khai báo requesterCountsAsApproval: việc tạo yêu cầu đã là sự đồng ý của người tạo. */
    REQUESTER_PRE_APPROVED;

    public boolean isEscalated() {
        return this == ESCALATED_REQUESTER_IS_APPROVER || this == ESCALATED_SUBJECT_IS_APPROVER
                || this == ESCALATED_NO_APPROVER;
    }
}
