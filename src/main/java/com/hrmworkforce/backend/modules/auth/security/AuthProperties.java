package com.hrmworkforce.backend.modules.auth.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/**
 * Cấu hình phiên đăng nhập (app.auth.*).
 *
 * @param refreshTokenTtl     thời hạn refresh token, gia hạn trượt mỗi lần refresh
 * @param refreshReuseGrace   thời gian ân hạn cho token vừa bị xoay vòng (nhiều tab cùng refresh)
 * @param maxSessionsPerUser  số phiên hoạt động tối đa mỗi user, vượt quá thì thu hồi phiên cũ nhất
 * @param sessionRetention    phiên hết hạn/bị thu hồi quá thời gian này sẽ bị job dọn dẹp xóa
 * @param cookie              thuộc tính cookie refresh_token
 */
@ConfigurationProperties("app.auth")
public record AuthProperties(
        Duration refreshTokenTtl,
        Duration refreshReuseGrace,
        int maxSessionsPerUser,
        Duration sessionRetention,
        Cookie cookie
) {

    public AuthProperties {
        requirePositive(refreshTokenTtl, "app.auth.refresh-token-ttl");
        requirePositive(sessionRetention, "app.auth.session-retention");
        if (refreshReuseGrace == null || refreshReuseGrace.isNegative()) {
            throw new IllegalStateException("app.auth.refresh-reuse-grace must be zero or positive");
        }
        if (maxSessionsPerUser < 1) {
            throw new IllegalStateException("app.auth.max-sessions-per-user must be at least 1");
        }
        cookie = cookie == null ? new Cookie(true) : cookie;
    }

    /**
     * @param secure cờ Secure của cookie; localhost vẫn hoạt động với Secure=true trên Chrome/Firefox
     */
    public record Cookie(boolean secure) {
    }

    private static void requirePositive(Duration value, String name) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalStateException(name + " must be a positive duration");
        }
    }
}
