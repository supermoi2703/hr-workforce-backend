package com.hrmworkforce.backend.modules.project.dto.request;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * Thêm người quan sát vào dự án.
 */
public record ObserverRequest(
        @NotNull UUID employeeId
) {
}
