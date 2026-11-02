package com.hrmworkforce.backend.modules.skill.dto.request;

import com.hrmworkforce.backend.modules.skill.constant.SkillConstants;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.math.BigDecimal;

/**
 * Nhân viên tự khai hoặc sửa một kỹ năng của mình.
 *
 * @param level           mức tự đánh giá 1–5 (docs/policies/skill.md)
 * @param yearsExperience số năm kinh nghiệm, một chữ số thập phân; có thể trống
 */
public record DeclareSkillRequest(
        @NotNull @Min(SkillConstants.MIN_LEVEL) @Max(SkillConstants.MAX_LEVEL) Integer level,
        @DecimalMin("0.0") @DecimalMax("50.0") @Digits(integer = 2, fraction = 1) BigDecimal yearsExperience,
        @Size(max = 500) String note
) {
}
