package com.hrmworkforce.backend.modules.auth.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.time.Duration;
import java.util.Base64;

/**
 * Cấu hình JWT (app.jwt.*). Secret là chuỗi Base64, tối thiểu 32 byte sau khi decode (yêu cầu của HS256).
 * Tạo secret: {@code openssl rand -base64 48}
 */
@ConfigurationProperties("app.jwt")
public record JwtProperties(String secret, String issuer, String audience, Duration accessTokenTtl) {

    public static final int MIN_SECRET_BYTES = 32;
    private static final String HMAC_SHA256 = "HmacSHA256";

    public JwtProperties {
        requireText(secret, "app.jwt.secret");
        requireText(issuer, "app.jwt.issuer");
        requireText(audience, "app.jwt.audience");
        if (accessTokenTtl == null || accessTokenTtl.isNegative() || accessTokenTtl.isZero()) {
            throw new IllegalStateException("app.jwt.access-token-ttl must be a positive duration");
        }
        if (decode(secret).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "app.jwt.secret must be at least " + MIN_SECRET_BYTES + " bytes after Base64 decoding");
        }
    }

    public SecretKey secretKey() {
        return new SecretKeySpec(decode(secret), HMAC_SHA256);
    }

    private static byte[] decode(String value) {
        try {
            return Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("app.jwt.secret must be a valid Base64 string", ex);
        }
    }

    private static void requireText(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " is required");
        }
    }
}
