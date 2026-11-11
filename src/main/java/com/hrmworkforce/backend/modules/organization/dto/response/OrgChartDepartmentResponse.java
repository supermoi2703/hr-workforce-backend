package com.hrmworkforce.backend.modules.organization.dto.response;

import java.util.List;
import java.util.UUID;

/**
 * Phòng ban trên cây tổ chức.
 *
 * @param executive        true = Ban Giám đốc (trưởng là giám đốc)
 * @param head             trưởng phòng còn hợp lệ; null = chỗ trống (chưa gán, đã nghỉ việc hoặc không còn thuộc phòng)
 * @param employeeCount    số người đang làm việc thuộc phòng, gồm cả trưởng phòng (của văn phòng nếu lọc); null nếu
 *                         {@code restricted}
 * @param withoutTeamCount trong số đó, người không thuộc team nào đang dùng của phòng (nút "trực thuộc phòng", gồm cả
 *                         trưởng phòng nếu trưởng phòng không thuộc team)
 * @param directStaffCount như {@code withoutTeamCount} nhưng không tính trưởng phòng: số người hiện dưới ô trưởng phòng
 * @param restricted       true = người xem không thấy hết người của phòng (ngoài phạm vi): chỉ thấy trưởng phòng, các số
 *                         người là null
 * @param teams            team đang dùng của phòng, sắp theo mã
 */
public record OrgChartDepartmentResponse(
        UUID id,
        String code,
        String name,
        boolean executive,
        OrgChartPersonResponse head,
        Long employeeCount,
        Long withoutTeamCount,
        Long directStaffCount,
        boolean restricted,
        List<OrgChartTeamResponse> teams
) {
}
