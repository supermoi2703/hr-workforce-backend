package com.hrmworkforce.backend.modules.skill.dto.request;

import com.hrmworkforce.backend.modules.skill.constant.SkillConstants;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

/**
 * Quản lý chốt mức của một kỹ năng cho cấp dưới (khác mức tự khai, hoặc thêm kỹ năng nhân viên chưa khai).
 */
public record VerifySkillRequest(
        @NotNull @Min(SkillConstants.MIN_LEVEL) @Max(SkillConstants.MAX_LEVEL) Integer level
) {
}
