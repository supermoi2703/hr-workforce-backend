package com.hrmworkforce.backend.modules.auth.security;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Tạo / xóa cookie refresh_token: HttpOnly, SameSite=Strict, Path=/api/auth.
 * Xóa cookie phải dùng đúng Path lúc tạo, nếu không trình duyệt sẽ không xóa.
 */
@Component
@RequiredArgsConstructor
public class RefreshTokenCookieService {

    public static final String COOKIE_NAME = "refresh_token";
    public static final String COOKIE_PATH = "/api/auth";
    private static final String SAME_SITE = "Strict";

    private final AuthProperties authProperties;

    public ResponseCookie build(String rawToken) {
        return base(rawToken, authProperties.refreshTokenTtl());
    }

    public ResponseCookie clear() {
        return base("", Duration.ZERO);
    }

    private ResponseCookie base(String value, Duration maxAge) {
        return ResponseCookie.from(COOKIE_NAME, value)
                .httpOnly(true)
                .secure(authProperties.cookie().secure())
                .sameSite(SAME_SITE)
                .path(COOKIE_PATH)
                .maxAge(maxAge)
                .build();
    }
}
