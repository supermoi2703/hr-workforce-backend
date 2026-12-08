package com.hrmworkforce.backend.modules.skill.dto.response;

import com.hrmworkforce.backend.modules.employee.enums.EmployeeLevel;

import java.util.List;
import java.util.UUID;

/**
 * Một nhân viên đạt mọi yêu cầu kỹ năng của lần tìm.
 *
 * @param level         cấp bậc trong hồ sơ (Junior, Senior...), không phải mức kỹ năng
 * @param matchedSkills các kỹ năng khớp yêu cầu, theo thứ tự yêu cầu
 * @param avatarUrl     link xem ảnh hồ sơ, có hạn ngắn; null = chưa có ảnh
 */
public record SkillSearchResultResponse(
        UUID employeeId,
        String employeeCode,
        String fullName,
        UUID officeId,
        UUID departmentId,
        UUID teamId,
        UUID positionId,
        EmployeeLevel level,
        List<EmployeeSkillResponse> matchedSkills,
        String avatarUrl
) {
}
