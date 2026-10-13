package com.hrmworkforce.backend.modules.auth.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.time.Duration;
import java.util.Base64;

/**
 * Cấu hình OTP kích hoạt tài khoản (app.activation.*).
 *
 * @param otpSecret       khóa HMAC (Base64, ≥ 32 byte) để băm OTP lưu trên Redis — KHÁC jwt secret
 * @param otpTtl          thời hạn OTP
 * @param maxAttempts     số lần nhập sai tối đa, vượt quá thì OTP bị hủy
 * @param resendCooldown  thời gian chờ giữa 2 lần gửi mã (áp dụng cả HR lẫn nhân viên)
 * @param maxSendsPerHour số lần nhân viên tự gửi lại mã mỗi giờ (HR không bị tính)
 * @param ipLimitPerHour  số request kích hoạt / gửi lại công khai tối đa mỗi giờ cho mỗi IP
 */
@ConfigurationProperties("app.activation")
public record ActivationProperties(
        String otpSecret,
        Duration otpTtl,
        int maxAttempts,
        Duration resendCooldown,
        int maxSendsPerHour,
        int ipLimitPerHour
) {

    public static final int MIN_SECRET_BYTES = 32;
    private static final String HMAC_SHA256 = "HmacSHA256";

    public ActivationProperties {
        if (otpSecret == null || otpSecret.isBlank()) {
            throw new IllegalStateException("app.activation.otp-secret is required");
        }
        if (decode(otpSecret).length < MIN_SECRET_BYTES) {
            throw new IllegalStateException(
                    "app.activation.otp-secret must be at least " + MIN_SECRET_BYTES + " bytes after Base64 decoding");
        }
        requirePositive(otpTtl, "app.activation.otp-ttl");
        requirePositive(resendCooldown, "app.activation.resend-cooldown");
        if (maxAttempts < 1 || maxSendsPerHour < 1 || ipLimitPerHour < 1) {
            throw new IllegalStateException(
                    "app.activation.max-attempts, max-sends-per-hour and ip-limit-per-hour must be at least 1");
        }
    }

    public SecretKey hmacKey() {
        return new SecretKeySpec(decode(otpSecret), HMAC_SHA256);
    }

    private static byte[] decode(String value) {
        try {
            return Base64.getDecoder().decode(value);
        } catch (IllegalArgumentException ex) {
            throw new IllegalStateException("app.activation.otp-secret must be a valid Base64 string", ex);
        }
    }

    private static void requirePositive(Duration value, String name) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalStateException(name + " must be a positive duration");
        }
    }
}
