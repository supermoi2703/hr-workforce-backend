package com.hrmworkforce.backend.modules.auth.controller;

import com.hrmworkforce.backend.modules.auth.entity.UserSession;
import com.hrmworkforce.backend.modules.auth.enums.SessionRevokeReason;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthRefreshIntegrationTest extends AbstractAuthFlowTest {

    @Autowired
    private UserRepository userRepository;

    @Test
    void refreshRotatesTokenWithinSameFamily() throws Exception {
        User user = users.create("refresh.ok@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        String oldToken = loginAndGetRefreshToken("refresh.ok@test.com");

        MvcResult result = refresh(oldToken)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andExpect(jsonPath("$.data.user.id").value(user.getId().toString()))
                .andReturn();
        String newToken = refreshTokenFrom(result);

        assertThat(newToken).isNotEqualTo(oldToken);
        UserSession oldSession = session(oldToken);
        UserSession newSession = session(newToken);
        assertThat(oldSession.getRevokedReason()).isEqualTo(SessionRevokeReason.ROTATED);
        assertThat(newSession.getRevokedAt()).isNull();
        assertThat(newSession.getFamilyId()).isEqualTo(oldSession.getFamilyId());
    }

    @Test
    void reuseWithinGracePeriodDoesNotRevokeFamily() throws Exception {
        users.create("refresh.grace@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        String oldToken = loginAndGetRefreshToken("refresh.grace@test.com");
        String newToken = refreshTokenFrom(refresh(oldToken).andReturn());

        refresh(oldToken)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("REFRESH_TOKEN_ROTATED"))
                .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));

        assertThat(session(newToken).getRevokedAt()).isNull();
        refresh(newToken).andExpect(status().isOk());
    }

    @Test
    void reuseAfterGracePeriodRevokesWholeFamily() throws Exception {
        users.create("refresh.reuse@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        String oldToken = loginAndGetRefreshToken("refresh.reuse@test.com");
        String newToken = refreshTokenFrom(refresh(oldToken).andReturn());

        // Giả lập token cũ đã bị xoay vòng từ 1 phút trước (quá 10 giây ân hạn)
        UserSession rotated = session(oldToken);
        rotated.setRevokedAt(Instant.now().minus(Duration.ofMinutes(1)));
        sessionRepository.saveAndFlush(rotated);

        refresh(oldToken)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"))
                .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("Max-Age=0")));

        List<UserSession> family = sessionRepository.findByFamilyId(rotated.getFamilyId());
        assertThat(family).hasSize(2).allSatisfy(s -> assertThat(s.getRevokedAt()).isNotNull());
        assertThat(session(newToken).getRevokedReason()).isEqualTo(SessionRevokeReason.REUSE_DETECTED);

        refresh(newToken)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
    }

    /** Tình huống thật: interceptor của frontend gắn access token đã hết hạn vào request refresh. */
    @Test
    void refreshIgnoresExpiredBearerToken() throws Exception {
        users.create("refresh.stale@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        String token = loginAndGetRefreshToken("refresh.stale@test.com");

        mockMvc.perform(post("/api/auth/refresh")
                        .header(HttpHeaders.ORIGIN, ALLOWED_ORIGIN)
                        .header(HttpHeaders.AUTHORIZATION, expiredBearer())
                        .cookie(refreshCookie(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty());
    }

    @Test
    void missingCookieReturnsInvalidRefreshToken() throws Exception {
        mockMvc.perform(post("/api/auth/refresh").header(HttpHeaders.ORIGIN, ALLOWED_ORIGIN))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
    }

    @Test
    void unknownTokenReturnsInvalidRefreshToken() throws Exception {
        refresh("this-token-does-not-exist")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
    }

    @Test
    void missingOrForeignOriginIsRejected() throws Exception {
        users.create("refresh.origin@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        String token = loginAndGetRefreshToken("refresh.origin@test.com");

        mockMvc.perform(post("/api/auth/refresh").cookie(refreshCookie(token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("INVALID_ORIGIN"));
        // Origin lạ bị CORS filter của Spring chặn (403) trước khi tới controller
        mockMvc.perform(post("/api/auth/refresh")
                        .header(HttpHeaders.ORIGIN, "http://evil.example.com")
                        .cookie(refreshCookie(token)))
                .andExpect(status().isForbidden());

        // Token không bị ảnh hưởng bởi các request bị từ chối
        refresh(token).andExpect(status().isOk());
    }

    @Test
    void lockedAccountCannotRefreshAndFamilyIsRevoked() throws Exception {
        User user = users.create("refresh.locked@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        String token = loginAndGetRefreshToken("refresh.locked@test.com");

        User managed = userRepository.findById(user.getId()).orElseThrow();
        managed.setStatus(UserStatus.LOCKED);
        userRepository.saveAndFlush(managed);

        refresh(token)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCOUNT_LOCKED"));

        assertThat(sessionRepository.findByUserId(user.getId()))
                .allSatisfy(s -> assertThat(s.getRevokedAt()).isNotNull())
                .anySatisfy(s -> assertThat(s.getRevokedReason()).isEqualTo(SessionRevokeReason.ACCOUNT_INACTIVE));
    }

    @Test
    void expiredSessionReturnsInvalidRefreshToken() throws Exception {
        users.create("refresh.expired@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        String token = loginAndGetRefreshToken("refresh.expired@test.com");

        UserSession session = session(token);
        session.setExpiresAt(Instant.now().minus(Duration.ofMinutes(1)));
        sessionRepository.saveAndFlush(session);

        refresh(token)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
    }

    private UserSession session(String rawToken) {
        return sessionRepository.findByTokenHash(tokenCodec.hash(rawToken)).orElseThrow();
    }
}
