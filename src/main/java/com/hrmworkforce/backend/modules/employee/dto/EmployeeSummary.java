package com.hrmworkforce.backend.modules.employee.dto;

import com.hrmworkforce.backend.modules.employee.enums.EmployeeLevel;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.enums.EmploymentType;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Thông tin nhân viên trả cho module khác qua EmployeeQueryService: chỉ cột tổ chức / công việc.
 * Cố ý KHÔNG có thông tin cá nhân (ngày sinh, địa chỉ, điện thoại, email cá nhân) để module khác không vô tình làm lộ.
 */
public record EmployeeSummary(
        UUID id,
        String employeeCode,
        String fullName,
        String workEmail,
        UUID officeId,
        UUID departmentId,
        UUID teamId,
        UUID positionId,
        EmployeeLevel level,
        EmploymentType employmentType,
        EmployeeStatus status,
        LocalDate hireDate,
        LocalDate terminationDate
) {
}
