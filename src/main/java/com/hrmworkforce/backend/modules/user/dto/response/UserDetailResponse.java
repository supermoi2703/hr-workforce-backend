package com.hrmworkforce.backend.modules.user.dto.response;

import com.hrmworkforce.backend.modules.user.enums.UserStatus;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** @param avatarUrl link ảnh đại diện của hồ sơ gắn tài khoản (có hạn ngắn); null nếu không có */
public record UserDetailResponse(
        UUID id,
        String email,
        String displayName,
        UserStatus status,
        Set<String> roles,
        UUID employeeId,
        Instant emailVerifiedAt,
        Instant lastLoginAt,
        Instant createdAt,
        String avatarUrl
) {
}
