package com.hrmworkforce.backend.modules.employee.dto.request;

import com.hrmworkforce.backend.modules.employee.enums.Gender;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Past;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * Thông tin cá nhân (thay cả nhóm: trường null = để trống). Ngày sinh phải đủ 15 tuổi (kiểm tra ở service).
 *
 * @param phone số Việt Nam: 0xxxxxxxxx hoặc +84xxxxxxxxx (9–10 chữ số sau đầu số)
 */
public record PersonalInfoRequest(
        @Pattern(regexp = "^(0|\\+84)[0-9]{9,10}$", message = "must be a Vietnamese phone number") String phone,
        @Email @Size(max = 254) String personalEmail,
        @Past LocalDate dateOfBirth,
        Gender gender,
        @Size(max = 255) String address
) {
}
