package com.hrmworkforce.backend.modules.overtime.enums;

// Vì sao phiếu bị hủy: PM hủy, nhân viên rút khai báo, đơn nghỉ cả ngày được duyệt.
public enum OvertimeCloseReason {
    PM_CANCELLED, WITHDRAWN, LEAVE_APPROVED
}
