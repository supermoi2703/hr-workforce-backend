package com.hrmworkforce.backend.modules.auth.service;

import com.hrmworkforce.backend.modules.auth.service.ActivationOtpService.IssueResult;
import com.hrmworkforce.backend.modules.auth.service.ActivationOtpService.IssueStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.RedisTestCleaner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ActivationOtpServiceTest extends AbstractIntegrationTest {

    @Autowired
    private ActivationOtpService otpService;
    @Autowired
    private StringRedisTemplate redis;
    @Autowired
    private RedisTestCleaner redisCleaner;

    private final UUID userId = UUID.randomUUID();

    @AfterEach
    void cleanUp() {
        redisCleaner.deleteByPattern("otp:*", "ratelimit:*");
    }

    @Test
    void issuesSixDigitCodeAndStoresOnlyHmac() {
        IssueResult result = otpService.issue(userId, true);

        assertThat(result.status()).isEqualTo(IssueStatus.ISSUED);
        assertThat(result.code()).matches("\\d{6}");
        Map<Object, Object> stored = redis.opsForHash().entries("otp:activation:" + userId);
        assertThat(stored.get("codeHash")).asString().hasSize(64).doesNotContain(result.code());
        assertThat(stored.get("attempts")).isEqualTo("0");
        assertThat(redis.getExpire("otp:activation:" + userId)).isBetween(1L, 300L);
    }

    @Test
    void correctCodeVerifiesOnce() {
        String code = otpService.issue(userId, true).code();

        assertThat(otpService.verify(userId, code)).isTrue();
        assertThat(otpService.verify(userId, code)).isFalse();
    }

    @Test
    void codeIsBoundToUser() {
        String code = otpService.issue(userId, true).code();

        assertThat(otpService.verify(UUID.randomUUID(), code)).isFalse();
    }

    @Test
    void fiveWrongAttemptsDestroyTheCode() {
        String code = otpService.issue(userId, true).code();
        String wrong = code.equals("000000") ? "111111" : "000000";

        for (int i = 0; i < 5; i++) {
            assertThat(otpService.verify(userId, wrong)).isFalse();
        }
        assertThat(otpService.verify(userId, code)).isFalse();
        assertThat(redis.hasKey("otp:activation:" + userId)).isFalse();
    }

    @Test
    void cooldownBlocksImmediateResend() {
        otpService.issue(userId, true);

        assertThat(otpService.issue(userId, true).status()).isEqualTo(IssueStatus.COOLDOWN);
        assertThat(otpService.issue(userId, false).status()).isEqualTo(IssueStatus.COOLDOWN);
    }

    @Test
    void hourlyLimitAppliesOnlyWithoutBypass() {
        for (int i = 0; i < 5; i++) {
            assertThat(otpService.issue(userId, false).status()).isEqualTo(IssueStatus.ISSUED);
            redis.delete("otp:activation:cooldown:" + userId);
        }

        assertThat(otpService.issue(userId, false).status()).isEqualTo(IssueStatus.HOURLY_LIMIT);
        redis.delete("otp:activation:cooldown:" + userId);
        assertThat(otpService.issue(userId, true).status()).isEqualTo(IssueStatus.ISSUED);
    }

    @Test
    void newCodeReplacesOldCode() {
        String first = otpService.issue(userId, true).code();
        redis.delete("otp:activation:cooldown:" + userId);
        String second = otpService.issue(userId, true).code();

        if (!first.equals(second)) {
            assertThat(otpService.verify(userId, first)).isFalse();
        }
        assertThat(otpService.verify(userId, second)).isTrue();
    }

    @Test
    void invalidateRemovesEverything() {
        otpService.issue(userId, true);

        otpService.invalidate(userId);

        assertThat(redis.keys("otp:activation:*" + userId)).isEmpty();
    }
}
