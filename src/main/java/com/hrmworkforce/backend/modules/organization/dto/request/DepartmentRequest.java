package com.hrmworkforce.backend.modules.organization.dto.request;

import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Tạo hoặc sửa phòng ban. Trưởng phòng gán bằng API riêng ({@code PUT /api/departments/{id}/head}).
 *
 * @param executive true = Ban Giám đốc (tối đa một phòng). Bỏ trống: tạo mới thì là false, sửa thì giữ nguyên
 */
public record DepartmentRequest(
        @NotBlank @Pattern(regexp = OrgConstants.CODE_REGEX, message = OrgConstants.CODE_MESSAGE) String code,
        @NotBlank @Size(max = 150) String name,
        Boolean executive
) {
}
