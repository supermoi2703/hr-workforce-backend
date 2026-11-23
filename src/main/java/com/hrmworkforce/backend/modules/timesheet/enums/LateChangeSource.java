package com.hrmworkforce.backend.modules.timesheet.enums;

// Nguồn của một thay đổi muộn sau khi kỳ đã chốt. Khớp ck_timesheet_late_changes_source.
public enum LateChangeSource {
    EXPLANATION_APPROVED, LEAVE_APPROVED, WFH_APPROVED, INCIDENT, HR_REQUEST, OVERTIME_APPROVED
}
