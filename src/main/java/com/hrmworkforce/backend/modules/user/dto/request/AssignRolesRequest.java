package com.hrmworkforce.backend.modules.user.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.Set;

/**
 * Thay TOÀN BỘ danh sách role của user. Mỗi user phải có ít nhất 1 role.
 */
public record AssignRolesRequest(
        @NotEmpty Set<@NotBlank String> roleCodes
) {
}
