package com.hrmworkforce.backend.infrastructure.redis;

import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.RedisTestCleaner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class RedisRateLimiterTest extends AbstractIntegrationTest {

    private static final String KEY = "ratelimit:test:limiter";

    @Autowired
    private RedisRateLimiter rateLimiter;
    @Autowired
    private StringRedisTemplate redis;
    @Autowired
    private RedisTestCleaner redisCleaner;

    @AfterEach
    void cleanUp() {
        redisCleaner.deleteByPattern("ratelimit:test:*");
    }

    @Test
    void allowsUpToLimitThenBlocks() {
        for (int i = 0; i < 3; i++) {
            assertThat(rateLimiter.tryAcquire(KEY, 3, Duration.ofMinutes(1))).isTrue();
        }
        assertThat(rateLimiter.tryAcquire(KEY, 3, Duration.ofMinutes(1))).isFalse();
    }

    @Test
    void keyExpiresWithWindow() {
        rateLimiter.tryAcquire(KEY, 3, Duration.ofMinutes(1));

        assertThat(redis.getExpire(KEY)).isBetween(1L, 60L);
    }

    @Test
    void keyWithoutTtlGetsTtlRestored() {
        redis.opsForValue().set(KEY, "1");

        rateLimiter.tryAcquire(KEY, 3, Duration.ofMinutes(1));

        assertThat(redis.getExpire(KEY)).isPositive();
    }
}
