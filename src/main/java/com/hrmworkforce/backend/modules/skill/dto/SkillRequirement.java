package com.hrmworkforce.backend.modules.skill.dto;

import java.util.Objects;
import java.util.UUID;

/**
 * Một yêu cầu khi tìm người: có kỹ năng {@code skillId} với mức hiệu lực từ {@code minLevel} trở lên.
 */
public record SkillRequirement(UUID skillId, int minLevel) {

    public SkillRequirement {
        Objects.requireNonNull(skillId, "skillId");
    }
}
