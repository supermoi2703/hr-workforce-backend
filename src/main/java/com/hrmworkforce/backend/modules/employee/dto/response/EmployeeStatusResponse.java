package com.hrmworkforce.backend.modules.employee.dto.response;

import java.util.List;

/**
 * Kết quả đổi trạng thái.
 *
 * @param warnings vd EMPLOYEE_IS_UNIT_HEAD: người này đang là trưởng phòng / trưởng team, HR nên gán trưởng mới
 */
public record EmployeeStatusResponse(EmployeeDetailResponse employee, List<String> warnings) {
}
