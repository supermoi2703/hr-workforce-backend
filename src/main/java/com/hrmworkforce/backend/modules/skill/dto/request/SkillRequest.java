package com.hrmworkforce.backend.modules.skill.dto.request;

import com.hrmworkforce.backend.modules.skill.constant.SkillConstants;
import com.hrmworkforce.backend.modules.skill.enums.SkillCategory;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Tạo hoặc sửa một kỹ năng trong danh mục. Mã lưu dạng viết HOA; tên không trùng (không phân biệt hoa thường).
 */
public record SkillRequest(
        @NotBlank @Pattern(regexp = SkillConstants.CODE_REGEX, message = SkillConstants.CODE_MESSAGE) String code,
        @NotBlank @Size(max = 100) String name,
        @NotNull SkillCategory category,
        @Size(max = 500) String description
) {
}
