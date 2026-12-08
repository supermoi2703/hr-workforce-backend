package com.hrmworkforce.backend.modules.organization.dto.response;

import java.util.UUID;

/**
 * Một người trên cây tổ chức. Mọi nhân viên đều có thể thấy một số người (cùng phòng, trưởng các phòng), nên chỉ có cột
 * danh bạ: không có cấp bậc, trạng thái, ngày vào làm hay thông tin cá nhân.
 *
 * @param id             employees.id
 * @param position       null nếu chức vụ không còn trong bảng
 * @param office         null nếu văn phòng không còn trong bảng
 * @param department     null nếu phòng ban không còn trong bảng
 * @param team           null nếu không thuộc team nào
 * @param departmentHead đang là trưởng (còn hợp lệ) của phòng mình; trưởng Ban Giám đốc là giám đốc
 * @param teamLead       đang là trưởng (còn hợp lệ) của team mình
 * @param avatarUrl      link xem ảnh hồ sơ (có hạn ngắn); null nếu chưa có ảnh. Ảnh hồ sơ, không phải ảnh khuôn mặt
 *                       chấm công (dữ liệu sinh trắc)
 */
public record OrgChartMemberResponse(
        UUID id,
        String employeeCode,
        String fullName,
        String workEmail,
        OrgUnitRefResponse position,
        OrgUnitRefResponse office,
        OrgUnitRefResponse department,
        OrgUnitRefResponse team,
        boolean departmentHead,
        boolean teamLead,
        String avatarUrl
) {
}
