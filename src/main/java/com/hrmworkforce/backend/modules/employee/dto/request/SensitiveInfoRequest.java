package com.hrmworkforce.backend.modules.employee.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * HR sửa thông tin nhạy cảm (thay cả nhóm: trường null = để trống).
 *
 * @param version null khi hồ sơ chưa có thông tin nhạy cảm; có rồi thì bắt buộc
 */
public record SensitiveInfoRequest(
        @Pattern(regexp = "^[0-9]{12}$", message = "must be 12 digits") String nationalId,
        @Past LocalDate nationalIdIssuedOn,
        @Size(max = 150) String nationalIdIssuedPlace,
        @Pattern(regexp = "^([0-9]{10}|[0-9]{13})$", message = "must be 10 or 13 digits") String taxCode,
        @Pattern(regexp = "^[0-9]{10}$", message = "must be 10 digits") String socialInsuranceNo,
        @Size(max = 100) String bankName,
        @Pattern(regexp = "^[0-9]{6,30}$", message = "must be 6 to 30 digits") String bankAccountNo,
        @Size(max = 150) String bankAccountHolder,
        @Min(0) @Max(20) int taxDependents,
        Long version
) {
}
