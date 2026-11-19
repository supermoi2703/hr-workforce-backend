package com.hrmworkforce.backend.modules.ai.policyqa;

import com.hrmworkforce.backend.common.exception.RateLimitExceededException;
import com.hrmworkforce.backend.infrastructure.redis.RedisRateLimiter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;

/**
 * Giới hạn số câu hỏi (docs/04 quy tắc 5): mỗi người mỗi phút và cả hệ thống mỗi phút. Giới hạn chung đặt dưới hạn mức
 * của nhà cung cấp (gói miễn phí Gemini thấp), để lúc nhiều người hỏi cùng lúc người dùng nhận 429 rõ ràng thay vì lỗi
 * khó hiểu từ nhà cung cấp.
 * <p>
 * Redis lỗi → bỏ qua giới hạn và ghi log (giống LoginRateLimiter).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PolicyQaRateLimiter {

    static final String USER_PREFIX = "ratelimit:ai:policy-qa:user:";
    static final String TOTAL_KEY = "ratelimit:ai:policy-qa:total";
    private static final Duration MINUTE = Duration.ofMinutes(1);

    private final RedisRateLimiter rateLimiter;
    private final PolicyQaProperties properties;

    /** @throws RateLimitExceededException khi người này hoặc cả hệ thống đã hỏi quá nhiều trong phút này */
    public void check(UUID userId) {
        try {
            String userKey = USER_PREFIX + userId;
            if (!rateLimiter.tryAcquire(userKey, properties.ratePerUserPerMinute(), MINUTE)) {
                throw new RateLimitExceededException(rateLimiter.ttl(userKey));
            }
            if (!rateLimiter.tryAcquire(TOTAL_KEY, properties.ratePerMinuteTotal(), MINUTE)) {
                throw new RateLimitExceededException(rateLimiter.ttl(TOTAL_KEY));
            }
        } catch (DataAccessException e) {
            log.warn("Rate limit check skipped, Redis unavailable: {}", e.getMessage());
        }
    }
}
