package com.hrmworkforce.backend.modules.employee.enums;

/** Loại nhân viên (06 A5). Khớp CHECK ck_employees_employment_type. */
public enum EmploymentType {
    /** Chính thức */
    FULL_TIME,
    /** Thử việc */
    PROBATION,
    /** Thực tập */
    INTERN,
    /** Cộng tác viên */
    CONTRACTOR
}
