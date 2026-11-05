package com.hrmworkforce.backend.modules.employee.dto.request;

import com.hrmworkforce.backend.modules.employee.enums.EmployeeLevel;
import com.hrmworkforce.backend.modules.employee.enums.EmploymentType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.UUID;

/**
 * HR tạo (POST) hoặc sửa (PUT) hồ sơ: thay toàn bộ các trường. Trạng thái đổi qua API riêng (/status).
 *
 * @param teamId   không bắt buộc; có thì phải thuộc departmentId
 * @param personal thông tin cá nhân (null = để trống); nhân viên cũng tự sửa được qua /api/employees/me
 * @param version  bắt buộc khi sửa (PUT), lấy từ lần đọc trước; bỏ qua khi tạo
 */
public record EmployeeRequest(
        @NotBlank @Size(max = 150) String fullName,
        @NotBlank @Email @Size(max = 254) String workEmail,
        @NotNull UUID officeId,
        @NotNull UUID departmentId,
        UUID teamId,
        @NotNull UUID positionId,
        @NotNull EmployeeLevel level,
        @NotNull EmploymentType employmentType,
        @NotNull LocalDate hireDate,
        @Valid PersonalInfoRequest personal,
        Long version
) {
}
