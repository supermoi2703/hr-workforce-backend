package com.hrmworkforce.backend.modules.project.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/*
 Một việc được tính KPI trong tháng (TaskQueryService.kpiTasksOf).
  - baselineEstimateMinutes: mốc ước lượng; việc chưa có mốc thì lấy ước lượng hiện tại và noBaseline = true.
  - baselineDueDate: mốc hạn, chưa có mốc thì hạn hiện tại.
  - firstCompletedAt: lần đầu xong (STATUS_CHANGED -> DONE, không có thì completed_at); null khi chưa xong. Việc chưa
    xong tới hết tháng của hạn tính trễ ở tháng đó, kể cả khi sau này mới xong.
  - onTime: xong lần đầu không sau hạn (ngày theo múi giờ văn phòng của dự án).
 */
public record KpiTaskRef(UUID taskId, UUID projectId, String taskKey, UUID assigneeEmployeeId,
                         Integer baselineEstimateMinutes, boolean noBaseline, LocalDate baselineDueDate,
                         Instant firstCompletedAt, boolean onTime) {
}
