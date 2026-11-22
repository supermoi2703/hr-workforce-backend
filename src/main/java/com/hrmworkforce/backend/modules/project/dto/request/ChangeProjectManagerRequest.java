package com.hrmworkforce.backend.modules.project.dto.request;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * Đổi PM.
 *
 * @param allocationPercent không dùng nữa (workload bước 3: tải tính từ task); vẫn nhận để client cũ không lỗi
 */
public record ChangeProjectManagerRequest(
        @NotNull UUID employeeId,
        @Deprecated Integer allocationPercent
) {
}
