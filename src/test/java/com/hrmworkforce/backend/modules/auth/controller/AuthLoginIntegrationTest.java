package com.hrmworkforce.backend.modules.auth.controller;

import com.hrmworkforce.backend.modules.auth.entity.UserSession;
import com.hrmworkforce.backend.modules.auth.enums.SessionRevokeReason;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MvcResult;

import java.sql.Timestamp;
import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthLoginIntegrationTest extends AbstractAuthFlowTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void successfulLoginReturnsTokensAndCreatesSession() throws Exception {
        User hr = users.create("login.ok@test.com", UserStatus.ACTIVE, RoleCodes.HR);

        MvcResult result = login("LOGIN.OK@test.com", "Password123")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.data.expiresIn").value(900))
                .andExpect(jsonPath("$.data.user.id").value(hr.getId().toString()))
                .andExpect(jsonPath("$.data.user.roles[0]").value("HR"))
                .andExpect(jsonPath("$.data.user.permissions", hasItems("user:read", "role:read")))
                .andExpect(jsonPath("$.data.refreshToken").doesNotExist())
                .andExpect(header().string(HttpHeaders.SET_COOKIE, allOf(
                        containsString("refresh_token="),
                        containsString("Path=/api/auth"),
                        containsString("Max-Age=604800"),
                        containsString("HttpOnly"),
                        containsString("Secure"),
                        containsString("SameSite=Strict"))))
                .andReturn();

        List<UserSession> sessions = sessionRepository.findByUserId(hr.getId());
        assertThat(sessions).hasSize(1);
        assertThat(sessions.getFirst().getTokenHash()).isEqualTo(tokenCodec.hash(refreshTokenFrom(result)));
        assertThat(sessions.getFirst().getUserAgent()).isEqualTo("JUnit");

        Timestamp lastLogin = jdbcTemplate.queryForObject(
                "select last_login_at from users where id = ?", Timestamp.class, hr.getId());
        assertThat(lastLogin).isNotNull();

        String accessToken = JsonPath.read(
                result.getResponse().getContentAsString(), "$.data.accessToken");
        mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value("login.ok@test.com"));
    }

    @Test
    void wrongPasswordUnknownEmailAndNoPasswordAllReturnSameError() throws Exception {
        users.create("login.wrong@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        users.create("login.nopass@test.com", null, UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        String[][] attempts = {
                {"login.wrong@test.com", "WrongPassword1"},
                {"nobody@test.com", "Password123"},
                {"login.nopass@test.com", "Password123"}
        };
        for (String[] attempt : attempts) {
            login(attempt[0], attempt[1])
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                    .andExpect(jsonPath("$.message").value("Invalid email or password"))
                    .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
        }
    }

    @Test
    void correctPasswordButInactiveAccountReturnsStatusSpecificError() throws Exception {
        users.create("login.locked@test.com", UserStatus.LOCKED, RoleCodes.EMPLOYEE);
        users.create("login.disabled@test.com", UserStatus.DISABLED, RoleCodes.EMPLOYEE);
        users.create("login.pending@test.com", UserStatus.PENDING, RoleCodes.EMPLOYEE);

        login("login.locked@test.com", "Password123")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));
        login("login.disabled@test.com", "Password123")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_DISABLED"));
        login("login.pending@test.com", "Password123")
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCOUNT_NOT_ACTIVATED"));
    }

    @Test
    void inactiveAccountWithWrongPasswordDoesNotRevealStatus() throws Exception {
        users.create("login.locked2@test.com", UserStatus.LOCKED, RoleCodes.EMPLOYEE);

        login("login.locked2@test.com", "WrongPassword1")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
    }

    @Test
    void loginIgnoresExpiredBearerToken() throws Exception {
        users.create("login.stale@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        mockMvc.perform(post("/api/auth/login")
                        .header(HttpHeaders.AUTHORIZATION, expiredBearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"login.stale@test.com\", \"password\": \"Password123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty());
    }

    @Test
    void invalidBodyReturnsValidationError() throws Exception {
        login("not-an-email", "")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void eleventhLoginRevokesOldestSession() throws Exception {
        User user = users.create("login.many@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        for (int i = 0; i < 11; i++) {
            loginAndGetRefreshToken("login.many@test.com");
        }

        List<UserSession> sessions = sessionRepository.findByUserId(user.getId()).stream()
                .sorted(Comparator.comparing(UserSession::getCreatedAt))
                .toList();
        assertThat(sessions).hasSize(11);
        assertThat(sessions.getFirst().getRevokedReason()).isEqualTo(SessionRevokeReason.SESSION_LIMIT);
        assertThat(sessions.subList(1, 11)).allSatisfy(s -> assertThat(s.getRevokedAt()).isNull());
    }
}
