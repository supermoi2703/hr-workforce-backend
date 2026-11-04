package com.hrmworkforce.backend.modules.skill.dto.request;

import com.hrmworkforce.backend.modules.skill.constant.SkillConstants;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Quản lý chốt mức của một kỹ năng cho cấp dưới (khác mức tự khai, hoặc thêm kỹ năng nhân viên chưa khai).
 *
 * @param note lý do cho nhân viên đọc; <b>bắt buộc</b> khi {@code level} khác mức nhân viên tự khai
 *             ({@code SKILL_CONFIRM_NOTE_REQUIRED}), không bắt buộc khi thêm hộ
 */
public record VerifySkillRequest(
        @NotNull @Min(SkillConstants.MIN_LEVEL) @Max(SkillConstants.MAX_LEVEL) Integer level,
        @Size(max = 500) String note
) {
}
