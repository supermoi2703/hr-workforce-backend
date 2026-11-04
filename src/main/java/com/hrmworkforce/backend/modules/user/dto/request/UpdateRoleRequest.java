package com.hrmworkforce.backend.modules.user.dto.request;

import com.hrmworkforce.backend.common.security.DataScope;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Set;

/**
 * Sửa role: tên, mô tả và TOÀN BỘ danh sách permission. Không sửa được mã role.
 *
 * @param dataScope phạm vi dữ liệu mới; null → giữ nguyên
 */
public record UpdateRoleRequest(
        @NotBlank @Size(max = 100) String name,
        @Size(max = 500) String description,
        @NotNull Set<@NotBlank String> permissionCodes,
        DataScope dataScope
) {
}
