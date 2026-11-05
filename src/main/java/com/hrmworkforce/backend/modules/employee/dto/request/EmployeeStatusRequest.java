package com.hrmworkforce.backend.modules.employee.dto.request;

import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * Đổi trạng thái hồ sơ.
 *
 * @param terminationDate bắt buộc khi sang TERMINATED (>= ngày vào làm); bỏ qua với trạng thái khác
 * @param reason          ghi vào audit
 */
public record EmployeeStatusRequest(
        @NotNull EmployeeStatus status,
        LocalDate terminationDate,
        @Size(max = 500) String reason,
        @NotNull Long version
) {
}
