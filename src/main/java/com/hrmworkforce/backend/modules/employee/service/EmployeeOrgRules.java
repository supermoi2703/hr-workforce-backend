package com.hrmworkforce.backend.modules.employee.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Kiểm tra đơn vị tổ chức của hồ sơ (bảng của module organization). Hai truy vấn chỉ đọc trực tiếp vào bảng teams /
 * departments vì OrgQueryService chưa có hàm tương ứng (đề nghị Quang thêm departmentOfTeam, unitsHeadedBy).
 */
@Component
@RequiredArgsConstructor
class EmployeeOrgRules {

    static final String WARNING_UNIT_HEAD = "EMPLOYEE_IS_UNIT_HEAD";

    private final OrgQueryService orgQueryService;
    private final JdbcTemplate jdbcTemplate;

    /** Đơn vị tồn tại, đang dùng, và team (nếu có) thuộc đúng phòng. */
    void requireValidUnits(UUID officeId, UUID departmentId, UUID teamId, UUID positionId) {
        List<String> invalid = new ArrayList<>();
        if (!orgQueryService.officeExists(officeId)) {
            invalid.add("officeId");
        }
        if (!orgQueryService.departmentExists(departmentId)) {
            invalid.add("departmentId");
        }
        if (!orgQueryService.positionExists(positionId)) {
            invalid.add("positionId");
        }
        if (teamId != null && (!orgQueryService.teamExists(teamId) || !teamInDepartment(teamId, departmentId))) {
            invalid.add("teamId");
        }
        if (!invalid.isEmpty()) {
            throw new BusinessException(ErrorCode.EMPLOYEE_ORG_UNIT_INVALID,
                    "Invalid organization unit: " + String.join(", ", invalid));
        }
    }

    /** Đang là trưởng phòng / trưởng team (bộ máy duyệt đã bỏ qua người vắng dài / nghỉ việc, chỉ cảnh báo HR). */
    boolean isUnitHead(UUID employeeId) {
        Integer count = jdbcTemplate.queryForObject("""
                select (select count(*) from departments where head_employee_id = ?)
                     + (select count(*) from teams where lead_employee_id = ?)
                """, Integer.class, employeeId, employeeId);
        return count != null && count > 0;
    }

    private boolean teamInDepartment(UUID teamId, UUID departmentId) {
        Integer count = jdbcTemplate.queryForObject("select count(*) from teams where id = ? and department_id = ?",
                Integer.class, teamId, departmentId);
        return count != null && count > 0;
    }
}
