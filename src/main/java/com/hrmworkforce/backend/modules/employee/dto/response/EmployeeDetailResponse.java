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
 * @param manager           mã và họ tên của quản lý đó (người xem thường không xem được hồ sơ của quản lý); null nếu không có
 * @param personal         null khi người xem không được thấy thông tin cá nhân (vd Manager)
 * @param account           tài khoản đăng nhập gắn hồ sơ; null nếu chưa cấp
 * @param version           gửi lại khi sửa (chống ghi đè)
 * @param avatarUrl         link ảnh đại diện (có hạn ngắn); null nếu chưa có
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
        EmployeeRef manager,
        PersonalInfoResponse personal,
        EmployeeAccount account,
        Long version,
        Instant updatedAt,
        String avatarUrl
) {

    /** Tham chiếu gọn tới một nhân viên khác (chỉ mã và họ tên). */
    public record EmployeeRef(UUID id, String employeeCode, String fullName) {
    }
}
