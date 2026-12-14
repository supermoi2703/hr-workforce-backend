package com.hrmworkforce.backend.modules.audit.enums;

/**
 * Loại đối tượng bị tác động. Danh mục dùng chung: module nào cần thì thêm giá trị của mình trong PR của module đó
 * (vd LEAVE_REQUEST), không định nghĩa enum riêng.
 */
public enum AuditTargetType {
    USER,
    ROLE,
    EMPLOYEE,
    CONTRACT,
    TRANSFER,
    ANNOUNCEMENT,
    ANNOUNCEMENT_CATEGORY,
    POLICY,
    APPROVAL_REQUEST,
    // Module tổ chức / dự án (Quang)
    OFFICE,
    ORG_UNIT,
    PROJECT,
    ALLOCATION,
    SKILL,
    WORK_CATEGORY,
    TIMESHEET_PERIOD,
    TIMESHEET_OFFICE_CLOSING,
    PAYROLL_PERIOD,
    PAYROLL_INPUT,
    KPI_PERIOD,
    KPI_REVIEW
}
