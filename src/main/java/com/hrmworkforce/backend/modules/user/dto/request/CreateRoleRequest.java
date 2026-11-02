package com.hrmworkforce.backend.modules.user.dto.request;

import com.hrmworkforce.backend.common.security.DataScope;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.Set;

/**
 * Tạo role tùy chỉnh. Mã role viết HOA, không đổi được sau khi tạo.
 *
 * @param dataScope phạm vi dữ liệu của role; null → SELF
 */
public record CreateRoleRequest(
        @NotBlank
        @Pattern(regexp = "^[A-Z][A-Z0-9_]{2,49}$",
                message = "must be 3-50 characters: uppercase letters, digits or underscore, starting with a letter")
        String code,
        @NotBlank @Size(max = 100) String name,
        @Size(max = 500) String description,
        @NotNull Set<@NotBlank String> permissionCodes,
        DataScope dataScope
) {
}
