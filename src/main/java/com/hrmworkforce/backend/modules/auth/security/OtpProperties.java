package com.hrmworkforce.backend.modules.auth.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.time.Duration;
import java.util.Base64;

/**
 * Cấu hình OTP dùng chung cho kích hoạt tài khoản và quên mật khẩu (app.otp.*).
 *
 * @param secret          khóa HMAC (Base64, ≥ 32 byte) để băm OTP lưu trên Redis — KHÁC jwt secret
 * @param ttl             thời hạn OTP
 * @param maxAttempts     số lần nhập sai tối đa, vượt quá thì OTP bị hủy
 * @param resendCooldown  thời gian chờ giữa 2 lần gửi mã
 * @param maxSendsPerHour số lần người dùng tự yêu cầu mã mỗi giờ (HR gửi lại không bị tính)
 * @param ipLimitPerHour  số request công khai (kích hoạt, gửi lại, quên / đặt lại mật khẩu) tối đa mỗi IP mỗi giờ
 */
@ConfigurationProperties("app.otp")
public record OtpProperties(
        String secret,
        Duration ttl,
        int maxAttempts,
        Duration resendCooldown,
        int maxSendsPerHour,
        int ipLimitPerHour
) {

    public static final int MIN_SECRET_BYTES = 32;
    private static final String HMAC_SHA256 = "HmacSHA256";

    public OtpProperties {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("app.otp.secret is required");
        }
        if (decode(secret).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "app.otp.secret must be at least " + MIN_SECRET_BYTES + " bytes after Base64 decoding");
        }
        requirePositive(ttl, "app.otp.ttl");
        requirePositive(resendCooldown, "app.otp.resend-cooldown");
        if (maxAttempts < 1 || maxSendsPerHour < 1 || ipLimitPerHour < 1) {
            throw new IllegalStateException(
                    "app.otp.max-attempts, max-sends-per-hour and ip-limit-per-hour must be at least 1");
        }
    }

    public SecretKey hmacKey() {
        return new SecretKeySpec(decode(secret), HMAC_SHA256);
    }

    private static byte[] decode(String value) {
        try {
            return Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("app.otp.secret must be a valid Base64 string", ex);
        }
    }

    private static void requirePositive(Duration value, String name) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalStateException(name + " must be a positive duration");
        }
    }
}
