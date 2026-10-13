package com.hrmworkforce.backend.modules.user.dto.response;

import com.hrmworkforce.backend.modules.user.enums.UserStatus;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record UserDetailResponse(
        UUID id,
        String email,
        String displayName,
        UserStatus status,
        Set<String> roles,
        UUID employeeId,
        Instant emailVerifiedAt,
        Instant lastLoginAt,
        Instant createdAt
) {
}
