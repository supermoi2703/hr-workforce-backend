package com.hrmworkforce.backend.modules.auth.service;

import com.hrmworkforce.backend.modules.auth.enums.OtpPurpose;
import com.hrmworkforce.backend.modules.auth.service.OtpService.IssueResult;
import com.hrmworkforce.backend.modules.auth.service.OtpService.IssueStatus;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.RedisTestCleaner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.util.Map;
import java.util.UUID;

import static com.hrmworkforce.backend.modules.auth.enums.OtpPurpose.ACTIVATION;
import static com.hrmworkforce.backend.modules.auth.enums.OtpPurpose.PASSWORD_RESET;
import static org.assertj.core.api.Assertions.assertThat;

class OtpServiceTest extends AbstractIntegrationTest {

    @Autowired
    private OtpService otpService;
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
        IssueResult result = otpService.issue(ACTIVATION, userId, true);

        assertThat(result.status()).isEqualTo(IssueStatus.ISSUED);
        assertThat(result.code()).matches("\\d{6}");
        Map<Object, Object> stored = redis.opsForHash().entries("otp:activation:" + userId);
        assertThat(stored.get("codeHash")).asString().hasSize(64).doesNotContain(result.code());
        assertThat(stored.get("attempts")).isEqualTo("0");
        assertThat(redis.getExpire("otp:activation:" + userId)).isBetween(1L, 300L);
    }

    @Test
    void correctCodeVerifiesOnceWhenConsumed() {
        String code = otpService.issue(ACTIVATION, userId, true).code();

        assertThat(otpService.verify(ACTIVATION, userId, code, true)).isTrue();
        assertThat(otpService.verify(ACTIVATION, userId, code, true)).isFalse();
    }

    @Test
    void notConsumedCodeStaysUntilInvalidated() {
        String code = otpService.issue(PASSWORD_RESET, userId, true).code();

        assertThat(otpService.verify(PASSWORD_RESET, userId, code, false)).isTrue();
        assertThat(otpService.verify(PASSWORD_RESET, userId, code, false)).isTrue();

        otpService.invalidate(PASSWORD_RESET, userId);
        assertThat(otpService.verify(PASSWORD_RESET, userId, code, false)).isFalse();
    }

    @Test
    void codeIsBoundToUserAndPurpose() {
        String code = otpService.issue(ACTIVATION, userId, true).code();

        assertThat(otpService.verify(ACTIVATION, UUID.randomUUID(), code, true)).isFalse();
        assertThat(otpService.verify(PASSWORD_RESET, userId, code, true)).isFalse();
        assertThat(otpService.verify(ACTIVATION, userId, code, true)).isTrue();
    }

    @Test
    void purposesHaveSeparateKeysAndCooldowns() {
        otpService.issue(ACTIVATION, userId, true);

        assertThat(otpService.issue(PASSWORD_RESET, userId, true).status()).isEqualTo(IssueStatus.ISSUED);
        assertThat(redis.hasKey("otp:activation:" + userId)).isTrue();
        assertThat(redis.hasKey("otp:password-reset:" + userId)).isTrue();
    }

    @Test
    void fiveWrongAttemptsDestroyTheCode() {
        String code = otpService.issue(ACTIVATION, userId, true).code();
        String wrong = code.equals("000000") ? "111111" : "000000";

        for (int i = 0; i < 5; i++) {
            assertThat(otpService.verify(ACTIVATION, userId, wrong, true)).isFalse();
        }
        assertThat(otpService.verify(ACTIVATION, userId, code, true)).isFalse();
        assertThat(redis.hasKey("otp:activation:" + userId)).isFalse();
    }

    @Test
    void cooldownBlocksImmediateResend() {
        otpService.issue(ACTIVATION, userId, true);

        assertThat(otpService.issue(ACTIVATION, userId, true).status()).isEqualTo(IssueStatus.COOLDOWN);
        assertThat(otpService.issue(ACTIVATION, userId, false).status()).isEqualTo(IssueStatus.COOLDOWN);
    }

    @Test
    void hourlyLimitAppliesOnlyWithoutBypass() {
        for (int i = 0; i < 5; i++) {
            assertThat(otpService.issue(ACTIVATION, userId, false).status()).isEqualTo(IssueStatus.ISSUED);
            redis.delete("otp:activation:cooldown:" + userId);
        }

        assertThat(otpService.issue(ACTIVATION, userId, false).status()).isEqualTo(IssueStatus.HOURLY_LIMIT);
        redis.delete("otp:activation:cooldown:" + userId);
        assertThat(otpService.issue(ACTIVATION, userId, true).status()).isEqualTo(IssueStatus.ISSUED);
    }

    @Test
    void newCodeReplacesOldCode() {
        String first = otpService.issue(ACTIVATION, userId, true).code();
        redis.delete("otp:activation:cooldown:" + userId);
        String second = otpService.issue(ACTIVATION, userId, true).code();

        if (!first.equals(second)) {
            assertThat(otpService.verify(ACTIVATION, userId, first, true)).isFalse();
        }
        assertThat(otpService.verify(ACTIVATION, userId, second, true)).isTrue();
    }

    @Test
    void invalidateAllPurposesRemovesEverything() {
        otpService.issue(ACTIVATION, userId, true);
        otpService.issue(PASSWORD_RESET, userId, true);

        otpService.invalidate(userId);

        for (OtpPurpose purpose : OtpPurpose.values()) {
            assertThat(redis.keys("otp:" + purpose.key() + ":*" + userId)).isEmpty();
        }
    }
}
