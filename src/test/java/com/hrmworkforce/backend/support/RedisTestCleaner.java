package com.hrmworkforce.backend.support;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Xóa key Redis theo pattern giữa các test (Redis container dùng chung cho mọi test: bộ đếm rate limit,
 * cooldown OTP... của test trước sẽ ảnh hưởng test sau nếu không dọn).
 */
@Component
@RequiredArgsConstructor
public class RedisTestCleaner {

    private final StringRedisTemplate redis;

    public void deleteByPattern(String... patterns) {
        for (String pattern : patterns) {
            Set<String> keys = redis.keys(pattern);
            if (keys != null && !keys.isEmpty()) {
                redis.delete(keys);
            }
        }
    }
}
