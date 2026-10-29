package com.hrmworkforce.backend.modules.organization.dto.response;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Một khoảng thời gian một người làm trưởng đơn vị. Ngày theo giờ Việt Nam.
 *
 * @param employeeCode null nếu hồ sơ không còn (không xảy ra khi employees không xóa cứng)
 * @param validTo      ngày cuối cùng còn giữ (tính cả ngày đó); null = đang giữ
 */
public record HeadHistoryResponse(
        UUID employeeId,
        String employeeCode,
        String fullName,
        LocalDate validFrom,
        LocalDate validTo
) {
}
