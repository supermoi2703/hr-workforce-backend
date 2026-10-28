package com.hrmworkforce.backend.modules.organization.dto.request;

import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * Tạo hoặc sửa team. Trưởng team gán bằng API riêng (cần bảng employees, làm sau).
 *
 * @param departmentId phòng ban chứa team; khi sửa phải giữ nguyên (chưa hỗ trợ chuyển team sang phòng khác)
 */
public record TeamRequest(
        @NotBlank @Pattern(regexp = OrgConstants.CODE_REGEX, message = OrgConstants.CODE_MESSAGE) String code,
        @NotBlank @Size(max = 150) String name,
        @NotNull UUID departmentId
) {
}
