package com.hrmworkforce.backend.modules.auth.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Kích hoạt tài khoản: OTP nhận qua email + mật khẩu do CHÍNH nhân viên tự đặt.
 * (So khớp ô "nhập lại mật khẩu" do frontend làm.)
 */
public record ActivateAccountRequest(
        @NotBlank @Email @Size(max = 254) String email,
        @NotBlank @Pattern(regexp = "^[0-9]{6}$", message = "must be 6 digits") String otp,
        @NotBlank @Size(max = 128) String password
) {

    /** Không để lộ OTP / mật khẩu nếu object bị log. */
    @Override
    public String toString() {
        return "ActivateAccountRequest[email=" + email + ", otp=***, password=***]";
    }
}
