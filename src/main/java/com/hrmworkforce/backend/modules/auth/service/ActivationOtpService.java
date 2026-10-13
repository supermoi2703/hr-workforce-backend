package com.hrmworkforce.backend.modules.auth.service;

import com.hrmworkforce.backend.infrastructure.redis.RedisRateLimiter;
import com.hrmworkforce.backend.modules.auth.security.ActivationProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * OTP kích hoạt tài khoản, lưu trên Redis:
 * <pre>
 * otp:activation:{userId}          Hash {codeHash, attempts}   TTL = otp-ttl (5 phút)
 * otp:activation:cooldown:{userId} String                      TTL = resend-cooldown (60s)
 * otp:activation:sent:{userId}     Counter                     TTL = 1 giờ (số lần nhân viên tự gửi lại)
 * </pre>
 * Chỉ lưu HMAC-SHA256(userId:code) với khóa bí mật của server: OTP 6 số chỉ có 1 triệu khả năng nên băm
 * thuần (SHA-256) sẽ bị tính ngược ngay; không có khóa thì không đoán được từ dữ liệu Redis.
 */
@Service
@RequiredArgsConstructor
public class ActivationOtpService {

    private static final String KEY_PREFIX = "otp:activation:";
    private static final String COOLDOWN_PREFIX = "otp:activation:cooldown:";
    private static final String SENT_PREFIX = "otp:activation:sent:";
    private static final String FIELD_HASH = "codeHash";
    private static final String FIELD_ATTEMPTS = "attempts";
    private static final Duration HOUR = Duration.ofHours(1);
    private static final int CODE_BOUND = 1_000_000;

    private final StringRedisTemplate redis;
    private final RedisRateLimiter rateLimiter;
    private final ActivationProperties properties;
    private final SecureRandom secureRandom = new SecureRandom();

    public enum IssueStatus { ISSUED, COOLDOWN, HOURLY_LIMIT }

    /** @param code mã gốc (chỉ có khi ISSUED) — dùng để gửi email, không bao giờ được lưu */
    public record IssueResult(IssueStatus status, String code) {
    }

    /**
     * Sinh OTP mới (thay mã cũ nếu có).
     *
     * @param bypassHourlyLimit true khi HR gửi / gửi lần đầu lúc tạo tài khoản: không tính vào giới hạn theo giờ
     */
    public IssueResult issue(UUID userId, boolean bypassHourlyLimit) {
        Boolean cooldownSet = redis.opsForValue()
                .setIfAbsent(COOLDOWN_PREFIX + userId, "1", properties.resendCooldown());
        if (!Boolean.TRUE.equals(cooldownSet)) {
            return new IssueResult(IssueStatus.COOLDOWN, null);
        }
        if (!bypassHourlyLimit
                && !rateLimiter.tryAcquire(SENT_PREFIX + userId, properties.maxSendsPerHour(), HOUR)) {
            return new IssueResult(IssueStatus.HOURLY_LIMIT, null);
        }

        String code = "%06d".formatted(secureRandom.nextInt(CODE_BOUND));
        String key = KEY_PREFIX + userId;
        redis.delete(key);
        redis.opsForHash().putAll(key, Map.of(FIELD_HASH, hmac(userId, code), FIELD_ATTEMPTS, "0"));
        redis.expire(key, properties.otpTtl());
        return new IssueResult(IssueStatus.ISSUED, code);
    }

    /**
     * Kiểm tra OTP. Mỗi lần gọi tính 1 lượt (kể cả đúng); quá max-attempts thì hủy OTP.
     * Đúng → xóa OTP (dùng 1 lần).
     */
    public boolean verify(UUID userId, String code) {
        String key = KEY_PREFIX + userId;
        HashOperations<String, String, String> hash = redis.opsForHash();
        if (!Boolean.TRUE.equals(redis.hasKey(key))) {
            return false;
        }
        Long attempts = hash.increment(key, FIELD_ATTEMPTS, 1);
        String storedHash = hash.get(key, FIELD_HASH);
        // Key vừa hết hạn giữa hasKey và increment → increment tạo key mới không có codeHash, không có TTL
        if (storedHash == null || attempts == null || attempts > properties.maxAttempts()) {
            redis.delete(key);
            return false;
        }

        boolean matches = MessageDigest.isEqual(
                storedHash.getBytes(StandardCharsets.UTF_8),
                hmac(userId, code).getBytes(StandardCharsets.UTF_8));
        if (matches || attempts >= properties.maxAttempts()) {
            redis.delete(key);
        }
        return matches;
    }

    /** Hủy mọi OTP / bộ đếm của user (tài khoản bị khóa, vô hiệu hóa, đã kích hoạt). */
    public void invalidate(UUID userId) {
        redis.delete(List.of(KEY_PREFIX + userId, COOLDOWN_PREFIX + userId, SENT_PREFIX + userId));
    }

    private String hmac(UUID userId, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(properties.hmacKey());
            byte[] digest = mac.doFinal((userId + ":" + code).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HmacSHA256 is not available", ex);
        }
    }
}
