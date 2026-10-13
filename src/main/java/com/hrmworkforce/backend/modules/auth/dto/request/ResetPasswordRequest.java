package com.hrmworkforce.backend.modules.auth.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Đặt lại mật khẩu bằng mã nhận qua email (một form: email + mã + mật khẩu mới).
 */
public record ResetPasswordRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "must be 6 digits") String otp,
        @NotBlank @Size(max = 128) String newPassword
) {

    /** Không để lộ OTP / mật khẩu nếu object bị log. */
    @Override
    public String toString() {
        return "ResetPasswordRequest[email=" + email + ", otp=***, newPassword=***]";
    }
}
