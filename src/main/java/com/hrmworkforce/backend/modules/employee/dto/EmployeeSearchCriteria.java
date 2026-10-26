package com.hrmworkforce.backend.modules.employee.dto;

import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;

import java.util.UUID;

/**
 * Điều kiện tìm nhân viên. Trường null → không lọc theo trường đó.
 *
 * @param keyword tìm theo mã nhân viên hoặc họ tên, không phân biệt hoa thường
 */
public record EmployeeSearchCriteria(
        UUID officeId,
        UUID departmentId,
        UUID teamId,
        EmployeeStatus status,
        String keyword
) {

    public static EmployeeSearchCriteria all() {
        return new EmployeeSearchCriteria(null, null, null, null, null);
    }
}
