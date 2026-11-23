package com.hrmworkforce.backend.modules.approval.enums;

/**
 * Loại yêu cầu duyệt. Danh mục dùng chung: module cần loại mới thì thêm vào đây trong PR của module đó
 * (không có CHECK trong DB). Mỗi loại cần đúng một {@code ApprovalHandler}.
 */
public enum ApprovalType {
    // Công / phép (Trường)
    LEAVE,
    /** Hủy đơn nghỉ ĐÃ duyệt: một yêu cầu mới, không sửa yêu cầu cũ. */
    LEAVE_CANCEL,
    WFH,
    // Hủy đơn WFH đã duyệt, như LEAVE_CANCEL.
    WFH_CANCEL,
    SHIFT_CHANGE,
    ATTENDANCE_EXPLANATION,
    // Tổ chức / dự án (Quang)
    ALLOCATION,
    TRANSFER,
    // Lương
    SALARY_ADJUSTMENT,
    // Duyệt bảng lương một kỳ (Trường): ref_id là id kỳ lương, một bước
    PAYROLL_APPROVAL,
    // Khai báo làm thêm giờ (Trường): ref_id là id phiếu overtime_requests, một bước PM dự án / trưởng phòng
    OVERTIME
}
