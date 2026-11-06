package com.hrmworkforce.backend.modules.project.dto;

import com.hrmworkforce.backend.modules.project.enums.ProjectStatus;
import com.hrmworkforce.backend.modules.project.enums.ProjectType;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Thông tin dự án trả cho module khác qua {@code ProjectQueryService}.
 */
public record ProjectSummary(
        UUID id,
        String code,
        String name,
        ProjectType type,
        boolean billable,
        UUID ownerDepartmentId,
        UUID officeId,
        LocalDate startDate,
        LocalDate endDate,
        ProjectStatus status
) {
}
