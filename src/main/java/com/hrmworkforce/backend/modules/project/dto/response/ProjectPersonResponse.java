package com.hrmworkforce.backend.modules.project.dto.response;

import java.util.UUID;

/**
 * Một người tham gia dự án, chỉ các trường dạng danh bạ.
 *
 * @param avatarUrl link xem ảnh hồ sơ, có hạn ngắn; null = chưa có ảnh, hiện chữ cái đầu
 */
public record ProjectPersonResponse(
        UUID id,
        String employeeCode,
        String fullName,
        String avatarUrl
) {
}
