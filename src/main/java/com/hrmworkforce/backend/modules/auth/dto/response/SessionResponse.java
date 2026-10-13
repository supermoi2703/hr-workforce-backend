package com.hrmworkforce.backend.modules.auth.dto.response;

import java.time.Instant;
import java.util.UUID;

/**
 * Một thiết bị / phiên đăng nhập đang hoạt động.
 *
 * @param lastActiveAt lần refresh gần nhất (hoặc lúc đăng nhập)
 * @param current      true nếu đây là phiên của chính request hiện tại (so theo cookie refresh_token)
 */
public record SessionResponse(
        UUID id,
        String ipAddress,
        String userAgent,
        Instant lastActiveAt,
        Instant expiresAt,
        boolean current
) {
}
