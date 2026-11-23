package com.hrmworkforce.backend.modules.project.dto;

import java.util.List;
import java.util.UUID;

// Việc hợp lệ để làm thêm giờ, kèm PM của dự án (PM đúng ngày làm thêm và PM hiện tại, không trùng).
public record OvertimeTaskRef(UUID taskId, UUID projectId, String projectCode, String projectName, String key,
                              String title, List<UUID> managerEmployeeIds) {

    public OvertimeTaskRef {
        managerEmployeeIds = managerEmployeeIds == null ? List.of() : List.copyOf(managerEmployeeIds);
    }
}
