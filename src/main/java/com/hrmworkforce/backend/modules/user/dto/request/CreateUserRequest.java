package com.hrmworkforce.backend.modules.user.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.util.Set;

/**
 * HR/Admin tạo tài khoản. Không có mật khẩu: nhân viên tự đặt khi kích hoạt bằng OTP.
 *
 * @param roleCodes không bắt buộc; rỗng → EMPLOYEE. Role khác EMPLOYEE cần quyền role:assign.
 */
public record CreateUserRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Size(max = 150) String displayName,
        Set<@NotBlank String> roleCodes
) {
}
