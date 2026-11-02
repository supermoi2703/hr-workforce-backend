package com.hrmworkforce.backend.modules.organization.dto.request;

import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Tạo hoặc sửa chức vụ. Tên là chức danh không kèm cấp bậc ("Developer", không phải "Developer Senior").
 */
public record PositionRequest(
        @NotBlank @Pattern(regexp = OrgConstants.CODE_REGEX, message = OrgConstants.CODE_MESSAGE) String code,
        @NotBlank @Size(max = 150) String name
) {
}
