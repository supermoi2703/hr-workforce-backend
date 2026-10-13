package com.hrmworkforce.backend.modules.auth.controller;

import com.hrmworkforce.backend.modules.auth.enums.SessionRevokeReason;
import com.hrmworkforce.backend.modules.auth.repository.UserSessionRepository;
import com.hrmworkforce.backend.modules.auth.security.RefreshTokenCodec;
import com.hrmworkforce.backend.modules.auth.security.RefreshTokenCookieService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractActivationFlowTest;
import com.hrmworkforce.backend.support.TestUserFactory;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PasswordChangeIntegrationTest extends AbstractActivationFlowTest {

    private static final String CHANGED_TEMPLATE = "mail/password-changed";
    private static final String NEW_PASSWORD = "BrandNewPass1";
    private static final String ORIGIN = "http://localhost:5173";

    @Autowired
    private UserSessionRepository sessionRepository;
    @Autowired
    private RefreshTokenCodec tokenCodec;

    /** Một lần đăng nhập: access token + refresh token (cookie). */
    private record Login(String accessToken, String refreshToken) {
    }

    @Test
    void changeKeepsCurrentSessionAndRevokesOthers() throws Exception {
        User user = users.create("p5.chg.ok@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        Login otherDevice = login(user.getEmail(), TestUserFactory.DEFAULT_PASSWORD);
        Login thisDevice = login(user.getEmail(), TestUserFactory.DEFAULT_PASSWORD);

        change(thisDevice, TestUserFactory.DEFAULT_PASSWORD, NEW_PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Password changed"));

        assertThat(sessionRepository.findByTokenHash(tokenCodec.hash(otherDevice.refreshToken())).orElseThrow()
                .getRevokedReason()).isEqualTo(SessionRevokeReason.PASSWORD_CHANGED);
        assertThat(sessionRepository.findByTokenHash(tokenCodec.hash(thisDevice.refreshToken())).orElseThrow()
                .getRevokedAt()).isNull();
        refresh(thisDevice.refreshToken()).andExpect(status().isOk());
        refresh(otherDevice.refreshToken()).andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));

        verifyAnyMailSent(user.getEmail(), CHANGED_TEMPLATE);
        loginRequest(user.getEmail(), NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void withoutRefreshCookieAllSessionsAreRevoked() throws Exception {
        User user = users.create("p5.chg.nocookie@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        Login device = login(user.getEmail(), TestUserFactory.DEFAULT_PASSWORD);

        mockMvc.perform(post("/api/auth/password/change")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + device.accessToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body(TestUserFactory.DEFAULT_PASSWORD, NEW_PASSWORD)))
                .andExpect(status().isOk());

        assertThat(sessionRepository.findByUserId(user.getId()))
                .allSatisfy(s -> assertThat(s.getRevokedAt()).isNotNull());
    }

    @Test
    void wrongCurrentPasswordIsRejected() throws Exception {
        User user = users.create("p5.chg.wrong@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        Login device = login(user.getEmail(), TestUserFactory.DEFAULT_PASSWORD);

        change(device, "WrongPass999", NEW_PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_INCORRECT"));
    }

    @Test
    void reusingAndWeakPasswordsAreRejected() throws Exception {
        User user = users.create("p5.chg.reuse@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        Login device = login(user.getEmail(), TestUserFactory.DEFAULT_PASSWORD);

        change(device, TestUserFactory.DEFAULT_PASSWORD, TestUserFactory.DEFAULT_PASSWORD)
                .andExpect(jsonPath("$.code").value("PASSWORD_REUSED"));
        change(device, TestUserFactory.DEFAULT_PASSWORD, "weak")
                .andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
    }

    @Test
    void accountWithoutPasswordGetsNoPasswordSet() throws Exception {
        User googleOnly = users.create("p5.chg.google@test.com", null, UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        mockMvc.perform(post("/api/auth/password/change")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(googleOnly))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("anything1", NEW_PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("NO_PASSWORD_SET"));
    }

    @Test
    void sixthAttemptWithinWindowIsRateLimited() throws Exception {
        User user = users.create("p5.chg.limit@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        Login device = login(user.getEmail(), TestUserFactory.DEFAULT_PASSWORD);

        for (int i = 0; i < 5; i++) {
            change(device, "WrongPass999", NEW_PASSWORD).andExpect(jsonPath("$.code").value("CURRENT_PASSWORD_INCORRECT"));
        }
        change(device, TestUserFactory.DEFAULT_PASSWORD, NEW_PASSWORD)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
    }

    @Test
    void requiresAccessToken() throws Exception {
        mockMvc.perform(post("/api/auth/password/change")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body("a", "b")))
                .andExpect(status().isUnauthorized());
    }

    private Login login(String email, String password) throws Exception {
        MvcResult result = loginRequest(email, password).andExpect(status().isOk()).andReturn();
        Cookie cookie = result.getResponse().getCookie(RefreshTokenCookieService.COOKIE_NAME);
        assertThat(cookie).isNotNull();
        String accessToken = JsonPath.read(result.getResponse().getContentAsString(), "$.data.accessToken");
        return new Login(accessToken, cookie.getValue());
    }

    private ResultActions loginRequest(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }

    private ResultActions change(Login device, String current, String next) throws Exception {
        return mockMvc.perform(post("/api/auth/password/change")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + device.accessToken())
                .cookie(new Cookie(RefreshTokenCookieService.COOKIE_NAME, device.refreshToken()))
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(current, next)));
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return mockMvc.perform(post("/api/auth/refresh")
                .header(HttpHeaders.ORIGIN, ORIGIN)
                .cookie(new Cookie(RefreshTokenCookieService.COOKIE_NAME, refreshToken)));
    }

    private static String body(String current, String next) {
        return "{\"currentPassword\":\"%s\",\"newPassword\":\"%s\"}".formatted(current, next);
    }
}
