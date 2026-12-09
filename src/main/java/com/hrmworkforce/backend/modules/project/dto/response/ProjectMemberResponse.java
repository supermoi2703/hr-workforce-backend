package com.hrmworkforce.backend.modules.project.dto.response;

import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.enums.WorkloadZone;

import java.time.LocalDate;
import java.util.List;

/**
 * Một người tham gia dự án.
 *
 * @param projectMinutesPerWeek phút mỗi tuần người đó làm cho dự án này, trung bình 4 tuần tới (tính từ task, README mục
 *                              7.2); null với người quan sát, hoặc khi người xem không được xem tải của người này
 * @param zone                  vùng tải chung của người đó trên mọi dự án trong 4 tuần tới; null cùng điều kiện trên
 * @param toDate                ngày cuối cùng; null = chưa có ngày kết thúc
 * @param skills                kỹ năng đang dùng, mức cao trước; null với người quan sát, hoặc khi người xem không điều
 *                              phối dự án (EDIT_ANY_TASK)
 */
public record ProjectMemberResponse(
        ProjectPersonResponse employee,
        ProjectRole role,
        Integer projectMinutesPerWeek,
        WorkloadZone zone,
        LocalDate fromDate,
        LocalDate toDate,
        List<MemberSkillResponse> skills
) {
}
