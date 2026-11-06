package com.hrmworkforce.backend.modules.project.dto.response;

import com.hrmworkforce.backend.modules.project.enums.ProjectRole;

import java.time.LocalDate;

/**
 * Một người tham gia dự án.
 *
 * @param allocationPercent null với người quan sát, hoặc khi người xem không được xem % của người này
 * @param toDate            ngày cuối cùng; null = chưa có ngày kết thúc
 */
public record ProjectMemberResponse(
        ProjectPersonResponse employee,
        ProjectRole role,
        Integer allocationPercent,
        LocalDate fromDate,
        LocalDate toDate
) {
}
