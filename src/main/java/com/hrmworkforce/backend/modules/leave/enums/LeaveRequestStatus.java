package com.hrmworkforce.backend.modules.leave.enums;

public enum LeaveRequestStatus {
    PENDING,
    APPROVED,
    REJECTED,
    WITHDRAWN,
    // Đơn đã duyệt rồi được duyệt hủy (yêu cầu LEAVE_CANCEL).
    CANCELLED;

    // Đơn còn giữ chỗ các ngày nghỉ: đơn khác không được trùng.
    public boolean holdsDays() {
        return this == PENDING || this == APPROVED;
    }
}
