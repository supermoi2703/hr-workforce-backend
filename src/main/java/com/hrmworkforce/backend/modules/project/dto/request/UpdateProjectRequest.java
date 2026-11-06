package com.hrmworkforce.backend.modules.project.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;

/**
 * Sửa thông tin vận hành của dự án (PM làm được, không cần duyệt).
 *
 * @param version phiên bản đọc được từ API; lệch → STALE_VERSION
 */
public record UpdateProjectRequest(
        @NotBlank @Size(max = 200) String name,
        @Size(max = 2000) String description,
        @NotNull LocalDate startDate,
        LocalDate endDate,
        @NotNull Long version
) {
}
