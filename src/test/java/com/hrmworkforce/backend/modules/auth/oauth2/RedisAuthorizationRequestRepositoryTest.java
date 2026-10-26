package com.hrmworkforce.backend.modules.auth.oauth2;

import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.RedisTestCleaner;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;

import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class RedisAuthorizationRequestRepositoryTest extends AbstractIntegrationTest {

    @Autowired
    private RedisAuthorizationRequestRepository repository;
    @Autowired
    private StringRedisTemplate redis;
    @Autowired
    private RedisTestCleaner redisCleaner;

    private final String state = UUID.randomUUID().toString();

    @AfterEach
    void cleanUp() {
        redisCleaner.deleteByPattern("oauth2:authreq:*");
    }

    @Test
    void saveStoresRequestWithTtlAndSetsStateCookie() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        repository.saveAuthorizationRequest(authorizationRequest(), new MockHttpServletRequest(), response);

        assertThat(redis.getExpire("oauth2:authreq:" + state)).isBetween(1L, 300L);
        assertThat(response.getHeader(HttpHeaders.SET_COOKIE))
                .contains("oauth2_state=" + state)
                .contains("HttpOnly")
                .contains("SameSite=Lax")
                .contains("Path=/login/oauth2/code");
    }

    @Test
    void loadReturnsSavedRequestWhenStateMatchesCookie() {
        save();

        OAuth2AuthorizationRequest loaded = repository.loadAuthorizationRequest(callback(state, state));

        assertThat(loaded).isNotNull();
        assertThat(loaded.getState()).isEqualTo(state);
        assertThat(loaded.getAttributes()).containsEntry("nonce", "test-nonce");
    }

    @Test
    void removeReturnsRequestOnlyOnce() {
        save();

        assertThat(repository.removeAuthorizationRequest(callback(state, state), new MockHttpServletResponse()))
                .isNotNull();
        assertThat(repository.removeAuthorizationRequest(callback(state, state), new MockHttpServletResponse()))
                .isNull();
        assertThat(redis.hasKey("oauth2:authreq:" + state)).isFalse();
    }

    @Test
    void removeClearsStateCookie() {
        save();
        MockHttpServletResponse response = new MockHttpServletResponse();

        repository.removeAuthorizationRequest(callback(state, state), response);

        assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).contains("oauth2_state=").contains("Max-Age=0");
    }

    @Test
    void stateWithoutMatchingCookieIsRejected() {
        save();

        // Login CSRF: callback của kẻ tấn công mở trên trình duyệt nạn nhân (không có / khác cookie)
        assertThat(repository.loadAuthorizationRequest(callback(state, null))).isNull();
        assertThat(repository.removeAuthorizationRequest(callback(state, "other-state"),
                new MockHttpServletResponse())).isNull();
        assertThat(redis.hasKey("oauth2:authreq:" + state)).isTrue();
    }

    @Test
    void unknownStateReturnsNull() {
        String unknown = UUID.randomUUID().toString();

        assertThat(repository.loadAuthorizationRequest(callback(unknown, unknown))).isNull();
    }

    @Test
    void corruptedValueReturnsNull() {
        redis.opsForValue().set("oauth2:authreq:" + state, "not-base64-serialized!");

        assertThat(repository.loadAuthorizationRequest(callback(state, state))).isNull();
    }

    private void save() {
        repository.saveAuthorizationRequest(authorizationRequest(), new MockHttpServletRequest(),
                new MockHttpServletResponse());
    }

    private OAuth2AuthorizationRequest authorizationRequest() {
        return OAuth2AuthorizationRequest.authorizationCode()
                .authorizationUri("https://accounts.google.com/o/oauth2/v2/auth")
                .clientId("test-google-client-id")
                .redirectUri("http://localhost/login/oauth2/code/google")
                .scopes(Set.of("openid", "email", "profile"))
                .state(state)
                .attributes(attributes -> attributes.put("nonce", "test-nonce"))
                .build();
    }

    private static MockHttpServletRequest callback(String stateParam, String cookieState) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/login/oauth2/code/google");
        request.setParameter("state", stateParam);
        request.setParameter("code", "auth-code");
        if (cookieState != null) {
            request.setCookies(new Cookie("oauth2_state", cookieState));
        }
        return request;
    }
}
