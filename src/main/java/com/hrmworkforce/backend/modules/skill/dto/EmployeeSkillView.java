package com.hrmworkforce.backend.modules.skill.dto;

import com.hrmworkforce.backend.modules.skill.enums.SkillCategory;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Kỹ năng của một nhân viên trả cho module khác qua {@code SkillQueryService} (AI-3, phân bổ 3.4).
 *
 * @param level       mức hiệu lực 1–5: mức quản lý đã chốt nếu có, không thì mức tự khai
 * @param confirmed   false = mức tự khai, chưa được quản lý xác nhận (người gọi tự quyết cách tính)
 * @param skillActive false = kỹ năng đã ngừng dùng trong danh mục
 */
public record EmployeeSkillView(
        UUID employeeId,
        UUID skillId,
        String skillCode,
        String skillName,
        SkillCategory category,
        int level,
        boolean confirmed,
        BigDecimal yearsExperience,
        boolean skillActive
) {
}
