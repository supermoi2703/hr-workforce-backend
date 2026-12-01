package com.hrmworkforce.backend.modules.employee.dto.response;

import com.hrmworkforce.backend.modules.employee.enums.EmployeeLevel;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.enums.EmploymentType;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Một dòng ở danh sách hồ sơ: chỉ thông tin tổ chức / công việc, không có thông tin cá nhân.
 *
 * @param avatarUrl link ảnh đại diện (có hạn ngắn); null nếu chưa có
 */
public record EmployeeListItem(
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
        LocalDate terminationDate,
        boolean hasAccount,
        String avatarUrl
) {
}
