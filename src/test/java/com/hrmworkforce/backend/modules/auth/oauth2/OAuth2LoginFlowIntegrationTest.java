package com.hrmworkforce.backend.modules.auth.oauth2;

import com.hrmworkforce.backend.config.AppProperties;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.RedisTestCleaner;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.util.MultiValueMap;
import org.springframework.web.util.UriComponents;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OAuth2LoginFlowIntegrationTest extends AbstractIntegrationTest {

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
    void authorizationRedirectsToGoogleWithStatePkceAndNonce() throws Exception {
        MockHttpServletResponse response = mockMvc.perform(get("/oauth2/authorization/google"))
                .andExpect(status().isFound())
                .andReturn().getResponse();

        UriComponents location = UriComponentsBuilder.fromUriString(response.getRedirectedUrl()).build();
        MultiValueMap<String, String> params = location.getQueryParams();
        assertThat(location.getHost()).isEqualTo("accounts.google.com");
        assertThat(params.getFirst("client_id")).isEqualTo("test-google-client-id");
        assertThat(params.getFirst("state")).isNotBlank();
        assertThat(params.getFirst("code_challenge")).isNotBlank();
        assertThat(params.getFirst("code_challenge_method")).isEqualTo("S256");
        assertThat(params.getFirst("nonce")).isNotBlank();
        assertThat(params.getFirst("prompt")).isEqualTo("select_account");

        String state = decode(params.getFirst("state"));
        assertThat(redis.hasKey("oauth2:authreq:" + state)).isTrue();
        assertThat(response.getCookie("oauth2_state")).isNotNull();
        assertThat(response.getCookie("oauth2_state").getValue()).isEqualTo(state);
        // Stateless: không tạo HttpSession
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).doesNotContain("JSESSIONID");
    }

    @Test
    void userCancelAtGoogleRedirectsToFrontendWithCancelled() throws Exception {
        String state = startFlow();

        mockMvc.perform(get("/login/oauth2/code/google")
                        .param("error", "access_denied")
                        .param("state", state)
                        .cookie(new Cookie("oauth2_state", state)))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(appProperties.frontendUrl() + "/login?error=GOOGLE_LOGIN_CANCELLED"));
        assertThat(redis.hasKey("oauth2:authreq:" + state)).isFalse();
    }

    @Test
    void callbackWithoutStateCookieIsRejected() throws Exception {
        String state = startFlow();

        // Login CSRF: link callback mở trên trình duyệt không bắt đầu luồng này
        mockMvc.perform(get("/login/oauth2/code/google")
                        .param("code", "attacker-code")
                        .param("state", state))
                .andExpect(status().isFound())
                .andExpect(redirectedUrl(appProperties.frontendUrl() + "/login?error=GOOGLE_LOGIN_FAILED"));
    }

    @Test
    void apiStillReturns401JsonInsteadOfRedirectingToGoogle() throws Exception {
        mockMvc.perform(get("/api/users"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void defaultLoginPageIsNotGenerated() throws Exception {
        mockMvc.perform(get("/login"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith("application/json"));
    }

    private String startFlow() throws Exception {
        String location = mockMvc.perform(get("/oauth2/authorization/google"))
                .andReturn().getResponse().getRedirectedUrl();
        return decode(UriComponentsBuilder.fromUriString(location).build().getQueryParams().getFirst("state"));
    }

    private static String decode(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }
}
