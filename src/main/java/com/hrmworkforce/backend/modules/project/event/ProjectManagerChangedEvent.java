package com.hrmworkforce.backend.modules.project.event;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Dự án vừa có PM mới, để thông báo 1.7 báo PM cũ và PM mới.
 *
 * @param previousEmployeeId null nếu dự án vừa tạo
 * @param effectiveFrom      PM mới bắt đầu từ ngày này
 */
public record ProjectManagerChangedEvent(
        UUID projectId,
        String projectCode,
        UUID previousEmployeeId,
        UUID newEmployeeId,
        LocalDate effectiveFrom
) {
}
