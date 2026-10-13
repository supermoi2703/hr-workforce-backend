package com.hrmworkforce.backend.modules.auth.controller;

import com.hrmworkforce.backend.modules.auth.enums.SessionRevokeReason;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.TestUserFactory;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthLogoutIntegrationTest extends AbstractAuthFlowTest {

    @Test
    void logoutRevokesSessionAndClearsCookie() throws Exception {
        users.create("logout.ok@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        String token = loginAndGetRefreshToken("logout.ok@test.com");

        logout(token)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, allOf(
                        containsString("refresh_token="),
                        containsString("Max-Age=0"),
                        containsString("Path=/api/auth"))));

        assertThat(sessionRepository.findByTokenHash(tokenCodec.hash(token)).orElseThrow().getRevokedReason())
                .isEqualTo(SessionRevokeReason.LOGOUT);
        refresh(token)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
    }

    @Test
    void logoutWithoutCookieIsStillSuccessful() throws Exception {
        mockMvc.perform(post("/api/auth/logout").header(HttpHeaders.ORIGIN, ALLOWED_ORIGIN))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")));
    }

    @Test
    void logoutRequiresAllowedOrigin() throws Exception {
        mockMvc.perform(post("/api/auth/logout"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_ORIGIN"));
    }

    @Test
    void logoutAllRevokesEverySessionOfUser() throws Exception {
        User user = users.create("logout.all@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        loginAndGetRefreshToken("logout.all@test.com");
        loginAndGetRefreshToken("logout.all@test.com");
        String body = login("logout.all@test.com", TestUserFactory.DEFAULT_PASSWORD)
                .andReturn().getResponse().getContentAsString();
        String accessToken = JsonPath.read(body, "$.data.accessToken");

        mockMvc.perform(post("/api/auth/logout-all").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")));

        assertThat(sessionRepository.findByUserId(user.getId()))
                .hasSize(3)
                .allSatisfy(s -> assertThat(s.getRevokedReason()).isEqualTo(SessionRevokeReason.LOGOUT_ALL));
    }

    @Test
    void logoutIgnoresInvalidBearerToken() throws Exception {
        users.create("logout.stale@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        String token = loginAndGetRefreshToken("logout.stale@test.com");

        mockMvc.perform(post("/api/auth/logout")
                        .header(HttpHeaders.ORIGIN, ALLOWED_ORIGIN)
                        .header(HttpHeaders.AUTHORIZATION, "Bearer garbage")
                        .cookie(refreshCookie(token)))
                .andExpect(status().isOk());
        assertThat(sessionRepository.findByTokenHash(tokenCodec.hash(token)).orElseThrow().getRevokedReason())
                .isEqualTo(SessionRevokeReason.LOGOUT);
    }

    /** logout-all CẦN access token → token hết hạn vẫn bị chặn như bình thường. */
    @Test
    void logoutAllStillRejectsExpiredBearerToken() throws Exception {
        mockMvc.perform(post("/api/auth/logout-all").header(HttpHeaders.AUTHORIZATION, expiredBearer()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("TOKEN_EXPIRED"));
    }

    @Test
    void logoutAllRequiresAccessToken() throws Exception {
        mockMvc.perform(post("/api/auth/logout-all"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }
}
