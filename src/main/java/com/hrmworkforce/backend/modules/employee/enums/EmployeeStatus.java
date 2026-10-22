package com.hrmworkforce.backend.modules.employee.enums;

/** Trạng thái làm việc. Khớp CHECK ck_employees_status. Không xóa cứng: nghỉ việc là TERMINATED. */
public enum EmployeeStatus {
    /** Đã nhận việc, chưa tới ngày vào làm */
    ONBOARDING,
    ACTIVE,
    /** Nghỉ dài hạn: thai sản, nghỉ không lương */
    ON_LEAVE,
    TERMINATED
}
