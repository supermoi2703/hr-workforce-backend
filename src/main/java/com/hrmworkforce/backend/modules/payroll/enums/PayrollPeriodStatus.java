package com.hrmworkforce.backend.modules.payroll.enums;

// Trạng thái kỳ lương. Khớp ck_payroll_periods_status. "Chờ duyệt" không phải trạng thái kỳ (đơn nằm ở ApprovalService).
public enum PayrollPeriodStatus {
    OPEN, LOCKED, CALCULATED, APPROVED, PUBLISHED, CLOSED
}
