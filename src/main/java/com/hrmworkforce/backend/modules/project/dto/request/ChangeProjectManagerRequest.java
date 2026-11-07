package com.hrmworkforce.backend.modules.project.dto.request;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * Đổi PM, hoặc đổi % thời gian của PM hiện tại.
 *
 * @param allocationPercent % thời gian của PM cho dự án, bội số của 5
 */
public record ChangeProjectManagerRequest(
        @NotNull UUID employeeId,
        @NotNull Integer allocationPercent
) {
}
