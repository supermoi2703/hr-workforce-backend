package com.hrmworkforce.backend.modules.project.dto.request;

import com.hrmworkforce.backend.modules.project.constant.ProjectConstants;
import com.hrmworkforce.backend.modules.project.enums.ProjectType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Tạo dự án và chỉ định PM.
 *
 * @param code                mã dự án, không đổi sau khi tạo
 * @param billable            có tính phí khách hàng không
 * @param pmAllocationPercent không dùng nữa (workload bước 3: tải tính từ task); vẫn nhận để client cũ không lỗi
 * @param endDate             ngày kết thúc dự kiến, có thể bỏ trống
 */
public record CreateProjectRequest(
        @NotBlank @Pattern(regexp = ProjectConstants.CODE_REGEX, message = ProjectConstants.CODE_MESSAGE) String code,
        @NotBlank @Size(max = 200) String name,
        @Size(max = 2000) String description,
        @NotNull ProjectType type,
        boolean billable,
        @NotNull UUID ownerDepartmentId,
        @NotNull UUID officeId,
        @NotNull UUID pmEmployeeId,
        @Deprecated Integer pmAllocationPercent,
        @NotNull LocalDate startDate,
        LocalDate endDate,
        Boolean sprintEnabled
) {
}
