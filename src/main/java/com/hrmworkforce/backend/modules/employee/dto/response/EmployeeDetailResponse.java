package com.hrmworkforce.backend.modules.employee.dto.response;

import com.hrmworkforce.backend.modules.employee.enums.EmployeeLevel;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.enums.EmploymentType;
import com.hrmworkforce.backend.modules.employee.spi.EmployeeAccountDirectory.EmployeeAccount;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Chi tiết hồ sơ.
 *
 * @param managerEmployeeId quản lý trực tiếp, suy ra từ tổ chức (không lưu); null nếu không có
 * @param personal          null khi người xem không được thấy thông tin cá nhân (vd Manager)
 * @param account           tài khoản đăng nhập gắn hồ sơ; null nếu chưa cấp
 * @param version           gửi lại khi sửa (chống ghi đè)
 */
public record EmployeeDetailResponse(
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
        UUID managerEmployeeId,
        PersonalInfoResponse personal,
        EmployeeAccount account,
        Long version,
        Instant updatedAt
) {
}
