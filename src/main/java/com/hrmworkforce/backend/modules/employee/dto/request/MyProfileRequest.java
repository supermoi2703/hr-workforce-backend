package com.hrmworkforce.backend.modules.employee.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;

/** Nhân viên tự sửa thông tin cá nhân của mình (thay cả nhóm). Các trường khác chỉ HR sửa. */
public record MyProfileRequest(
        @NotNull @Valid PersonalInfoRequest personal,
        @NotNull Long version
) {
}
