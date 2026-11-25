package com.hrmworkforce.backend.modules.project.ai;

import com.hrmworkforce.backend.common.exception.RateLimitExceededException;
import com.hrmworkforce.backend.infrastructure.redis.RedisRateLimiter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.UUID;

/**
 * Giới hạn số lần gọi LLM của trợ lý phân bổ: mỗi người mỗi phút và cả hệ thống mỗi phút. Khoá riêng, không dùng
 * chung với hỏi đáp chính sách. Redis lỗi → bỏ qua giới hạn và ghi log (giống {@code PolicyQaRateLimiter}).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AllocationAiRateLimiter {

    static final String USER_PREFIX = "ratelimit:ai:allocation:user:";
    static final String TOTAL_KEY = "ratelimit:ai:allocation:total";
    private static final Duration MINUTE = Duration.ofMinutes(1);

    private final RedisRateLimiter rateLimiter;
    private final AllocationAiProperties properties;

    /** @throws RateLimitExceededException khi người này hoặc cả hệ thống đã gọi quá nhiều trong phút này */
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
            log.warn("Allocation AI rate limit check skipped, Redis unavailable: {}", e.getMessage());
        }
    }
}
