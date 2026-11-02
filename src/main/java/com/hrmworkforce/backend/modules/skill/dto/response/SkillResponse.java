package com.hrmworkforce.backend.modules.skill.dto.response;

import com.hrmworkforce.backend.modules.skill.enums.SkillCategory;

import java.util.UUID;

/**
 * @param active false = đã ngừng dùng
 */
public record SkillResponse(
        UUID id,
        String code,
        String name,
        SkillCategory category,
        String description,
        boolean active
) {
}
