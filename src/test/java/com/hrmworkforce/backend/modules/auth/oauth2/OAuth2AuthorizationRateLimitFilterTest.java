package com.hrmworkforce.backend.modules.auth.oauth2;

import com.hrmworkforce.backend.config.AppProperties;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.RedisTestCleaner;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Giới hạn 20 lần bắt đầu đăng nhập Google / IP / phút (application-test.yaml). */
class OAuth2AuthorizationRateLimitFilterTest extends AbstractIntegrationTest {

    @Autowired
    private StringRedisTemplate redis;
    @Autowired
    private RedisTestCleaner redisCleaner;
    @Autowired
    private AppProperties appProperties;

    @AfterEach
    void cleanUp() {
        redisCleaner.deleteByPattern("oauth2:authreq:*");
    }

    @Test
    void twentyFirstAttemptInAMinuteIsRedirectedWithoutStoringState() throws Exception {
        for (int i = 0; i < 20; i++) {
            mockMvc.perform(get("/oauth2/authorization/google").with(fromIp("198.51.100.7")))
                    .andExpect(status().isFound())
                    .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl())
                            .startsWith("https://accounts.google.com/"));
        }
        assertThat(redis.keys("oauth2:authreq:*")).hasSize(20);

        mockMvc.perform(get("/oauth2/authorization/google").with(fromIp("198.51.100.7")))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(appProperties.frontendUrl() + "/login?error=TOO_MANY_REQUESTS"));
        assertThat(redis.keys("oauth2:authreq:*")).hasSize(20);

        // IP khác không bị ảnh hưởng
        mockMvc.perform(get("/oauth2/authorization/google").with(fromIp("198.51.100.8")))
                .andExpect(result -> assertThat(result.getResponse().getRedirectedUrl())
                        .startsWith("https://accounts.google.com/"));
    }

    private static RequestPostProcessor fromIp(String ip) {
        return request -> {
            request.setRemoteAddr(ip);
            return request;
        };
    }
}
