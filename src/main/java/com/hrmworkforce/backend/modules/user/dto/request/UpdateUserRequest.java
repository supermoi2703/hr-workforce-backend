package com.hrmworkforce.backend.modules.user.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Admin/HR sửa thông tin tài khoản. Đổi email không nằm trong phạm vi P4.
 */
public record UpdateUserRequest(
        @NotBlank @Size(max = 150) String displayName
) {
}
