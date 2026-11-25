package com.hrmworkforce.backend.modules.skill.dto;

import com.hrmworkforce.backend.modules.skill.enums.SkillCategory;

import java.util.UUID;

/**
 * Một kỹ năng trong danh mục (không gắn với nhân viên): cho module khác cần đọc cả danh mục, ví dụ trợ lý phân bổ AI
 * đoán kỹ năng từ mô tả việc.
 */
public record SkillCatalogEntry(UUID id, String code, String name, SkillCategory category, String description) {
}
