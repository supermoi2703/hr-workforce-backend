package com.hrmworkforce.backend.modules.auth.service;

import com.hrmworkforce.backend.infrastructure.redis.RedisRateLimiter;
import com.hrmworkforce.backend.modules.auth.enums.OtpPurpose;
import com.hrmworkforce.backend.modules.auth.security.OtpProperties;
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
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * OTP 6 số lưu trên Redis, dùng cho kích hoạt tài khoản và quên mật khẩu ({@link OtpPurpose}):
 * <pre>
 * otp:{purpose}:{userId}          Hash {codeHash, attempts}   TTL = app.otp.ttl (5 phút)
 * otp:{purpose}:cooldown:{userId} String                      TTL = resend-cooldown (60s)
 * otp:{purpose}:sent:{userId}     Counter                     TTL = 1 giờ (số lần người dùng tự yêu cầu)
 * </pre>
 * Chỉ lưu HMAC-SHA256(userId:purpose:code) với khóa bí mật của server: OTP 6 số chỉ có 1 triệu khả năng nên
 * băm thuần (SHA-256) sẽ bị tính ngược ngay; purpose nằm trong HMAC nên mã kích hoạt không dùng để reset được.
 */
@Service
@RequiredArgsConstructor
public class OtpService {

    private static final String FIELD_HASH = "codeHash";
    private static final String FIELD_ATTEMPTS = "attempts";
    private static final Duration HOUR = Duration.ofHours(1);
    private static final int CODE_BOUND = 1_000_000;

    private final StringRedisTemplate redis;
    private final RedisRateLimiter rateLimiter;
    private final OtpProperties properties;
    private final SecureRandom secureRandom = new SecureRandom();

    public enum IssueStatus { ISSUED, COOLDOWN, HOURLY_LIMIT }

    /** @param code mã gốc (chỉ có khi ISSUED) — dùng để gửi email, không bao giờ được lưu */
    public record IssueResult(IssueStatus status, String code) {
    }

    /**
     * Sinh OTP mới (thay mã cũ cùng mục đích nếu có).
     *
     * @param bypassHourlyLimit true khi HR gửi / gửi lần đầu lúc tạo tài khoản: không tính vào giới hạn theo giờ
     */
    public IssueResult issue(OtpPurpose purpose, UUID userId, boolean bypassHourlyLimit) {
        Boolean cooldownSet = redis.opsForValue()
                .setIfAbsent(cooldownKey(purpose, userId), "1", properties.resendCooldown());
        if (!Boolean.TRUE.equals(cooldownSet)) {
            return new IssueResult(IssueStatus.COOLDOWN, null);
        }
        if (!bypassHourlyLimit
                && !rateLimiter.tryAcquire(sentKey(purpose, userId), properties.maxSendsPerHour(), HOUR)) {
            return new IssueResult(IssueStatus.HOURLY_LIMIT, null);
        }

        String code = "%06d".formatted(secureRandom.nextInt(CODE_BOUND));
        String key = codeKey(purpose, userId);
        redis.delete(key);
        redis.opsForHash().putAll(key, Map.of(FIELD_HASH, hmac(purpose, userId, code), FIELD_ATTEMPTS, "0"));
        redis.expire(key, properties.ttl());
        return new IssueResult(IssueStatus.ISSUED, code);
    }

    /**
     * Kiểm tra OTP. Mỗi lần gọi tính 1 lượt (kể cả đúng); quá max-attempts thì hủy OTP.
     *
     * @param consume true → đúng mã thì xóa ngay (dùng 1 lần). false → giữ mã để nơi gọi kiểm tra thêm
     *                (vd mật khẩu mới trùng mật khẩu cũ) rồi tự gọi {@link #invalidate(OtpPurpose, UUID)}.
     */
    public boolean verify(OtpPurpose purpose, UUID userId, String code, boolean consume) {
        String key = codeKey(purpose, userId);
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
                hmac(purpose, userId, code).getBytes(StandardCharsets.UTF_8));
        if ((matches && consume) || (!matches && attempts >= properties.maxAttempts())) {
            redis.delete(key);
        }
        return matches;
    }

    /** Hủy OTP + bộ đếm của một mục đích (vd đã đặt lại mật khẩu xong). */
    public void invalidate(OtpPurpose purpose, UUID userId) {
        redis.delete(List.of(codeKey(purpose, userId), cooldownKey(purpose, userId), sentKey(purpose, userId)));
    }

    /** Hủy OTP của MỌI mục đích (tài khoản bị khóa / vô hiệu hóa). */
    public void invalidate(UUID userId) {
        List<String> keys = new ArrayList<>();
        for (OtpPurpose purpose : OtpPurpose.values()) {
            keys.addAll(List.of(codeKey(purpose, userId), cooldownKey(purpose, userId), sentKey(purpose, userId)));
        }
        redis.delete(keys);
    }

    private static String codeKey(OtpPurpose purpose, UUID userId) {
        return "otp:" + purpose.key() + ":" + userId;
    }

    private static String cooldownKey(OtpPurpose purpose, UUID userId) {
        return "otp:" + purpose.key() + ":cooldown:" + userId;
    }

    private static String sentKey(OtpPurpose purpose, UUID userId) {
        return "otp:" + purpose.key() + ":sent:" + userId;
    }

    private String hmac(OtpPurpose purpose, UUID userId, String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(properties.hmacKey());
            byte[] digest = mac.doFinal((userId + ":" + purpose.key() + ":" + code).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HmacSHA256 is not available", ex);
        }
    }
}
