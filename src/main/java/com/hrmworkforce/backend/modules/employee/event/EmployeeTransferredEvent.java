package com.hrmworkforce.backend.modules.employee.event;

import java.util.UUID;

/**
 * Hồ sơ vừa đổi văn phòng / phòng ban / team / chức vụ vì điều chuyển có hiệu lực. Phát trong transaction đổi hồ sơ;
 * listener chạy ĐỒNG BỘ, cùng transaction. Đang nghe: module approval (giao lại các bước đang chờ, C12).
 * Trường nào không đổi thì from = to.
 */
public record EmployeeTransferredEvent(
        UUID employeeId,
        UUID fromOfficeId,
        UUID fromDepartmentId,
        UUID fromTeamId,
        UUID toOfficeId,
        UUID toDepartmentId,
        UUID toTeamId
) {
}
