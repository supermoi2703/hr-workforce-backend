package com.hrmworkforce.backend.modules.project.dto.response;

import java.util.UUID;

/**
 * Một người tham gia dự án, chỉ các trường dạng danh bạ.
 */
public record ProjectPersonResponse(
        UUID id,
        String employeeCode,
        String fullName
) {
}
