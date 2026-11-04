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
 * @param confirmedNote         ghi chú của người xác nhận; null nếu không có
 * @param confirmedByName       họ tên người xác nhận. Chỉ điền ở API kỹ năng của một người (/me/skills,
 *                              /employees/{id}/skills, xác nhận / chốt mức); null ở kết quả tìm và hàng chờ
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
        Instant updatedAt,
        String confirmedNote,
        String confirmedByName
) {

    public EmployeeSkillResponse withConfirmedByName(String name) {
        return new EmployeeSkillResponse(skillId, skillCode, skillName, category, skillActive, selfLevel,
                confirmedLevel, level, confirmed, yearsExperience, note, confirmedByEmployeeId, confirmedAt,
                updatedAt, confirmedNote, name);
    }
}
