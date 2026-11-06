package com.hrmworkforce.backend.modules.project.dto.request;

import com.hrmworkforce.backend.modules.project.enums.ProjectType;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/**
 * Sửa phần cấp trên quyết định của dự án.
 *
 * @param version phiên bản đọc được từ API; lệch → STALE_VERSION
 */
public record ProjectSettingsRequest(
        @NotNull ProjectType type,
        boolean billable,
        @NotNull UUID ownerDepartmentId,
        @NotNull UUID officeId,
        @NotNull Long version
) {
}
