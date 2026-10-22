package com.hrmworkforce.backend.modules.auth.service;

import com.hrmworkforce.backend.common.exception.RateLimitExceededException;
import com.hrmworkforce.backend.common.util.EmailUtils;
import com.hrmworkforce.backend.common.web.ClientIpResolver;
import com.hrmworkforce.backend.infrastructure.redis.RedisRateLimiter;
import com.hrmworkforce.backend.modules.auth.security.AuthProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;

/**
 * Giới hạn đăng nhập bằng mật khẩu (thay cho khóa tài khoản sau N lần sai):
 * <pre>
 * ratelimit:login:req:ip:{ipBucket}            mọi request /login     ipMaxRequestsPerMinute / 1 phút
 * ratelimit:login:fail:ip:{ipBucket}           lần sai                ipMaxFailures / failureWindow
 * ratelimit:login:fail:email:{sha256(email)}   lần sai                emailMaxFailures / failureWindow
 * </pre>
 * <ul>
 *     <li>Kiểm tra TRƯỚC khi chạy BCrypt: bị chặn thì 429 ngay, kể cả khi mật khẩu đúng.</li>
 *     <li>Đếm theo email cả khi email không tồn tại → 429 không làm lộ email nào có thật.</li>
 *     <li>Email được băm trong key: không lưu email dạng rõ trên Redis.</li>
 *     <li>Redis lỗi → fail-open (vẫn cho đăng nhập, ghi log): đăng nhập được quan trọng hơn giới hạn.</li>
 * </ul>
 */
@Slf4j
@Component
public class LoginRateLimiter {

    private static final String REQUEST_IP_PREFIX = "ratelimit:login:req:ip:";
    private static final String FAILURE_IP_PREFIX = "ratelimit:login:fail:ip:";
    private static final String FAILURE_EMAIL_PREFIX = "ratelimit:login:fail:email:";
    private static final Duration MINUTE = Duration.ofMinutes(1);

    private final RedisRateLimiter rateLimiter;
    private final AuthProperties.LoginLimit limits;

    @Autowired
    public LoginRateLimiter(RedisRateLimiter rateLimiter, AuthProperties authProperties) {
        this(rateLimiter, authProperties.loginLimit());
    }

    public LoginRateLimiter(RedisRateLimiter rateLimiter, AuthProperties.LoginLimit limits) {
        this.rateLimiter = rateLimiter;
        this.limits = limits;
    }

    /** @throws RateLimitExceededException khi IP gửi quá nhiều request, hoặc email / IP đã sai quá số lần */
    public void ensureAllowed(String email, String ip) {
        Optional<Duration> blocked;
        try {
            blocked = check(email, ip);
        } catch (DataAccessException ex) {
            log.warn("Login rate limit skipped, Redis unavailable: {}", ex.getMessage());
            return;
        }
        if (blocked.isPresent()) {
            throw new RateLimitExceededException(blocked.get());
        }
    }

    /** Phạm vi bị chặn khi bộ đếm lần sai chạm ngưỡng. */
    public enum LockoutScope { EMAIL, IP }

    /** Bộ đếm vừa chạm ngưỡng ở lần sai này (chỉ xảy ra MỘT lần mỗi cửa sổ) → ghi audit LOGIN_LOCKED_OUT. */
    public record LockoutStarted(LockoutScope scope, Duration retryAfter) {
    }

    /** @return có giá trị đúng một lần khi email hoặc IP vừa bị chặn (ưu tiên EMAIL nếu cả hai) */
    public Optional<LockoutStarted> recordFailure(String email, String ip) {
        try {
            String emailKey = emailKey(email);
            String ipKey = FAILURE_IP_PREFIX + bucket(ip);
            long emailCount = rateLimiter.increment(emailKey, limits.failureWindow());
            long ipCount = rateLimiter.increment(ipKey, limits.failureWindow());
            if (emailCount == limits.emailMaxFailures()) {
                return Optional.of(new LockoutStarted(LockoutScope.EMAIL, rateLimiter.ttl(emailKey)));
            }
            if (ipCount == limits.ipMaxFailures()) {
                return Optional.of(new LockoutStarted(LockoutScope.IP, rateLimiter.ttl(ipKey)));
            }
        } catch (DataAccessException ex) {
            log.warn("Cannot record login failure, Redis unavailable: {}", ex.getMessage());
        }
        return Optional.empty();
    }

    /** Đăng nhập đúng → xóa bộ đếm sai của email (bộ đếm IP giữ nguyên). */
    public void recordSuccess(String email) {
        try {
            rateLimiter.reset(emailKey(email));
        } catch (DataAccessException ex) {
            log.warn("Cannot reset login failures, Redis unavailable: {}", ex.getMessage());
        }
    }

    private Optional<Duration> check(String email, String ip) {
        String requestKey = REQUEST_IP_PREFIX + bucket(ip);
        if (!rateLimiter.tryAcquire(requestKey, limits.ipMaxRequestsPerMinute(), MINUTE)) {
            return Optional.of(rateLimiter.ttl(requestKey));
        }
        return rateLimiter.blockedFor(emailKey(email), limits.emailMaxFailures())
                .or(() -> rateLimiter.blockedFor(FAILURE_IP_PREFIX + bucket(ip), limits.ipMaxFailures()));
    }

    private static String bucket(String ip) {
        return ClientIpResolver.rateLimitBucket(ip);
    }

    static String emailKey(String email) {
        String normalized = email == null ? "" : EmailUtils.normalize(email);
        return FAILURE_EMAIL_PREFIX + sha256(normalized);
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is not available", ex);
        }
    }
}
