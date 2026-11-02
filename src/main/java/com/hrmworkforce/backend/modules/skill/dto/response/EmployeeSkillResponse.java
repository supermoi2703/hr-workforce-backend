package com.hrmworkforce.backend.modules.skill.dto.response;

import com.hrmworkforce.backend.modules.skill.enums.SkillCategory;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * Một kỹ năng của một nhân viên.
 *
 * @param skillActive           false = kỹ năng đã ngừng dùng trong danh mục (hiển thị nhãn "ngừng dùng")
 * @param selfLevel             mức nhân viên tự khai; null = quản lý thêm hộ
 * @param confirmedLevel        mức quản lý chốt; null = chưa xác nhận
 * @param level                 mức hiệu lực: confirmedLevel nếu có, không thì selfLevel
 * @param confirmedByEmployeeId người xác nhận (employees.id); null nếu chưa xác nhận hoặc Admin chưa gắn hồ sơ
 */
public record EmployeeSkillResponse(
        UUID skillId,
        String skillCode,
        String skillName,
        SkillCategory category,
        boolean skillActive,
        Integer selfLevel,
        Integer confirmedLevel,
        int level,
        boolean confirmed,
        BigDecimal yearsExperience,
        String note,
        UUID confirmedByEmployeeId,
        Instant confirmedAt,
        Instant updatedAt
) {
}
