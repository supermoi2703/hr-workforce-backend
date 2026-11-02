package com.hrmworkforce.backend.modules.organization.dto.request;

import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.organization.enums.MinWageRegion;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Tạo hoặc sửa văn phòng (PUT thay toàn bộ các trường).
 *
 * @param timezone      IANA id; bỏ trống → Asia/Ho_Chi_Minh
 * @param minWageRegion vùng lương tối thiểu, cho phép trống
 */
public record OfficeRequest(
        @NotBlank @Pattern(regexp = OrgConstants.CODE_REGEX, message = OrgConstants.CODE_MESSAGE) String code,
        @NotBlank @Size(max = 150) String name,
        @Size(max = 100) String city,
        @Size(max = 500) String address,
        @Size(max = 50) String timezone,
        MinWageRegion minWageRegion
) {
}
