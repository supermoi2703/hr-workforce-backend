package com.hrmworkforce.backend.modules.auth.service;

import com.hrmworkforce.backend.common.exception.RateLimitExceededException;
import com.hrmworkforce.backend.infrastructure.redis.RedisRateLimiter;
import com.hrmworkforce.backend.modules.auth.security.AuthProperties.LoginLimit;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Redis thật, instance riêng với giới hạn nhỏ: email 3 lần sai, IP 4 lần sai, IP 5 request / phút.
 * Mỗi test dùng IP riêng; AbstractIntegrationTest dọn ratelimit:login:* sau mỗi test.
 */
class LoginRateLimiterTest extends AbstractIntegrationTest {

    @Autowired
    private RedisRateLimiter redisRateLimiter;

    private LoginRateLimiter limiter;

    @BeforeEach
    void setUp() {
        limiter = new LoginRateLimiter(redisRateLimiter, new LoginLimit(3, 4, Duration.ofMinutes(15), 5, 20));
    }

    @Test
    void ipFailuresAcrossDifferentEmailsBlockTheIp() {
        String ip = "10.0.0.1";
        for (int i = 0; i < 4; i++) {
            limiter.recordFailure("spray" + i + "@test.com", ip);
        }

        assertBlocked(() -> limiter.ensureAllowed("another@test.com", ip), 900);
        assertThatCode(() -> limiter.ensureAllowed("another@test.com", "10.0.0.2")).doesNotThrowAnyException();
    }

    @Test
    void emailFailuresBlockFromAnyIp() {
        for (int i = 0; i < 3; i++) {
            limiter.recordFailure("victim@test.com", "10.0.1." + i);
        }

        assertBlocked(() -> limiter.ensureAllowed("Victim@Test.com", "10.0.1.99"), 900);
    }

    @Test
    void successResetsOnlyTheEmailCounter() {
        String ip = "10.0.2.1";
        for (int i = 0; i < 3; i++) {
            limiter.recordFailure("reset@test.com", ip);
        }
        limiter.recordSuccess("reset@test.com");

        assertThatCode(() -> limiter.ensureAllowed("reset@test.com", ip)).doesNotThrowAnyException();
        limiter.recordFailure("other@test.com", ip); // IP: 4 lần sai → bị chặn
        assertBlocked(() -> limiter.ensureAllowed("reset@test.com", ip), 900);
    }

    @Test
    void totalRequestsPerIpAreLimitedPerMinute() {
        String ip = "10.0.3.1";
        for (int i = 0; i < 5; i++) {
            limiter.ensureAllowed("user" + i + "@test.com", ip);
        }

        assertBlocked(() -> limiter.ensureAllowed("user9@test.com", ip), 60);
    }

    @Test
    void ipv6AddressesInSameSlash64ShareTheCounter() {
        for (int i = 0; i < 4; i++) {
            limiter.recordFailure("v6-" + i + "@test.com", "2001:db8:1:2::" + Integer.toHexString(i + 1));
        }

        assertBlocked(() -> limiter.ensureAllowed("v6@test.com", "2001:db8:1:2:ffff::1"), 900);
        assertThatCode(() -> limiter.ensureAllowed("v6@test.com", "2001:db8:1:3::1")).doesNotThrowAnyException();
    }

    private static void assertBlocked(Runnable action, long maxSeconds) {
        assertThatThrownBy(action::run)
                .isInstanceOf(RateLimitExceededException.class)
                .satisfies(ex -> assertThat(((RateLimitExceededException) ex).retryAfterSeconds())
                        .isBetween(1L, maxSeconds));
    }
}
