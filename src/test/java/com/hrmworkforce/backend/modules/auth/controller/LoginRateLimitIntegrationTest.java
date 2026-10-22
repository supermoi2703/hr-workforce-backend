package com.hrmworkforce.backend.modules.auth.controller;

import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Giới hạn theo email (5 lần sai / 15 phút, cấu hình trong application-test.yaml).
 * Giới hạn theo IP được test trong LoginRateLimiterTest (test chung IP 127.0.0.1 nên đặt rất cao ở đây).
 */
class LoginRateLimitIntegrationTest extends AbstractAuthFlowTest {

    private static final String WRONG = "WrongPassword1";

    @Autowired
    private StringRedisTemplate redis;

    @Test
    void fiveFailuresBlockEvenTheCorrectPassword() throws Exception {
        users.create("rl.block@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        failTimes("rl.block@test.com", 5);

        login("rl.block@test.com", "Password123")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
                .andExpect(result -> assertThat(Integer.parseInt(
                        result.getResponse().getHeader(HttpHeaders.RETRY_AFTER))).isBetween(1, 900));
    }

    @Test
    void unknownEmailIsLimitedTheSameWay() throws Exception {
        failTimes("rl.nobody@test.com", 5);

        login("rl.nobody@test.com", WRONG)
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void successfulLoginResetsTheEmailCounter() throws Exception {
        users.create("rl.reset@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        failTimes("rl.reset@test.com", 4);
        login("rl.reset@test.com", "Password123").andExpect(status().isOk());

        failTimes("rl.reset@test.com", 4);
        login("rl.reset@test.com", "Password123").andExpect(status().isOk());
    }

    @Test
    void correctPasswordOnInactiveAccountIsNotCountedAsFailure() throws Exception {
        users.create("rl.locked@test.com", UserStatus.LOCKED, RoleCodes.EMPLOYEE);

        for (int i = 0; i < 7; i++) {
            login("rl.locked@test.com", "Password123")
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
        }
    }

    @Test
    void emailIsNormalizedAndNotStoredInPlainText() throws Exception {
        login("RL.Case@test.com", WRONG);
        login("rl.case@TEST.com", WRONG);
        failTimes("rl.case@test.com", 3);

        login("rl.case@test.com", WRONG).andExpect(status().isTooManyRequests());
        Set<String> keys = redis.keys("ratelimit:login:fail:email:*");
        assertThat(keys).isNotEmpty().noneMatch(key -> key.contains("@"));
    }

    private void failTimes(String email, int times) throws Exception {
        for (int i = 0; i < times; i++) {
            login(email, WRONG)
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        }
    }
}
