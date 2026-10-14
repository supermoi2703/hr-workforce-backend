package com.hrmworkforce.backend.infrastructure.redis;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Optional;

/**
 * Giới hạn số lần thực hiện trong một cửa sổ thời gian cố định (fixed window), đếm trên Redis.
 * Dùng chung cho mọi module (kích hoạt tài khoản ở P5, login ở P8...).
 */
@Component
@RequiredArgsConstructor
public class RedisRateLimiter {

    private final StringRedisTemplate redis;

    /**
     * Tăng bộ đếm của key; trả true nếu vẫn trong giới hạn.
     * Key mới được đặt TTL = window; key không có TTL (do lỗi trước đó) cũng được đặt lại TTL.
     */
    public boolean tryAcquire(String key, int limit, Duration window) {
        return increment(key, window) <= limit;
    }

    /**
     * Tăng bộ đếm và trả giá trị mới (Redis trả null → 0). Dùng khi cần biết đúng thời điểm chạm ngưỡng
     * ({@code count == limit}), ví dụ để ghi audit một lần khi bắt đầu bị chặn.
     */
    public long increment(String key, Duration window) {
        Long count = redis.opsForValue().increment(key);
        if (count == null) {
            return 0;
        }
        if (count == 1 || Long.valueOf(-1).equals(redis.getExpire(key))) {
            redis.expire(key, window);
        }
        return count;
    }

    /**
     * Chỉ đọc bộ đếm (không tăng). Đã đạt {@code limit} → trả thời gian chờ còn lại (TTL của key).
     */
    public Optional<Duration> blockedFor(String key, int limit) {
        String value = redis.opsForValue().get(key);
        if (value == null || Long.parseLong(value) < limit) {
            return Optional.empty();
        }
        return Optional.of(ttl(key));
    }

    /** Thời gian còn lại của cửa sổ đếm (tối thiểu 1 giây) — dùng cho header Retry-After. */
    public Duration ttl(String key) {
        Long ttlSeconds = redis.getExpire(key);
        return ttlSeconds == null || ttlSeconds <= 0 ? Duration.ofSeconds(1) : Duration.ofSeconds(ttlSeconds);
    }

    public void reset(String key) {
        redis.delete(key);
    }
}
