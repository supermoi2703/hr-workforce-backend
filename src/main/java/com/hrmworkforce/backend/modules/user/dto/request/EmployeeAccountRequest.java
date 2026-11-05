package com.hrmworkforce.backend.modules.user.dto.request;

import jakarta.validation.constraints.NotBlank;

import java.util.Set;

/**
 * Cấp tài khoản từ hồ sơ: email = work_email, tên = họ tên của hồ sơ.
 *
 * @param roleCodes không bắt buộc; rỗng → EMPLOYEE. Role khác EMPLOYEE cần quyền role:assign (như POST /api/users)
 */
public record EmployeeAccountRequest(Set<@NotBlank String> roleCodes) {
}
