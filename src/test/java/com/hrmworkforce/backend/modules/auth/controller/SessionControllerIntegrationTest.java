package com.hrmworkforce.backend.modules.auth.controller;

import com.hrmworkforce.backend.modules.auth.enums.SessionRevokeReason;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.TestTokens;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class SessionControllerIntegrationTest extends AbstractAuthFlowTest {

    @Autowired
    private TestTokens tokens;

    @Test
    void listMySessionsMarksCurrentOne() throws Exception {
        User user = users.create("sess.list@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        loginAndGetRefreshToken("sess.list@test.com");
        String currentToken = loginAndGetRefreshToken("sess.list@test.com");

        mockMvc.perform(get("/api/auth/sessions")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(user))
                        .cookie(refreshCookie(currentToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andExpect(jsonPath("$.data[*].current", containsInAnyOrder(true, false)))
                .andExpect(jsonPath("$.data[0].userAgent").value("JUnit"));
    }

    @Test
    void revokeAnotherOfMySessions() throws Exception {
        User user = users.create("sess.revoke@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        String otherDevice = loginAndGetRefreshToken("sess.revoke@test.com");
        String thisDevice = loginAndGetRefreshToken("sess.revoke@test.com");
        String otherSessionId = sessionRepository.findByTokenHash(tokenCodec.hash(otherDevice))
                .orElseThrow().getId().toString();

        mockMvc.perform(delete("/api/auth/sessions/{id}", otherSessionId)
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)))
                .andExpect(status().isOk());

        refresh(otherDevice)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
        refresh(thisDevice).andExpect(status().isOk());
    }

    @Test
    void cannotRevokeSomeoneElsesSession() throws Exception {
        User owner = users.create("sess.owner@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        User other = users.create("sess.other@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        String token = loginAndGetRefreshToken("sess.owner@test.com");
        String sessionId = sessionRepository.findByTokenHash(tokenCodec.hash(token)).orElseThrow().getId().toString();

        mockMvc.perform(delete("/api/auth/sessions/{id}", sessionId)
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(other)))
                .andExpect(status().isNotFound());
        refresh(token).andExpect(status().isOk());
        assertThat(owner.getId()).isNotNull();
    }

    @Test
    void adminCanViewAndForceLogoutUserSessions() throws Exception {
        User admin = users.create("sess.admin@test.com", UserStatus.ACTIVE, RoleCodes.ADMIN);
        User target = users.create("sess.target@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        loginAndGetRefreshToken("sess.target@test.com");
        loginAndGetRefreshToken("sess.target@test.com");

        String body = mockMvc.perform(get("/api/users/{id}/sessions", target.getId())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data", hasSize(2)))
                .andReturn().getResponse().getContentAsString();
        List<Boolean> current = JsonPath.read(body, "$.data[*].current");
        assertThat(current).containsOnly(false);

        mockMvc.perform(post("/api/users/{id}/logout-all", target.getId())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(status().isOk());

        assertThat(sessionRepository.findByUserId(target.getId()))
                .allSatisfy(s -> assertThat(s.getRevokedReason()).isEqualTo(SessionRevokeReason.FORCED_BY_ADMIN));
    }

    @Test
    void hrWithoutSessionReadAllCannotViewSessions() throws Exception {
        User hr = users.create("sess.hr@test.com", UserStatus.ACTIVE, RoleCodes.HR);
        User target = users.create("sess.target2@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        mockMvc.perform(get("/api/users/{id}/sessions", target.getId())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isForbidden());
    }

    @Test
    void hrCannotForceLogoutAdmin() throws Exception {
        User hr = users.create("sess.hr2@test.com", UserStatus.ACTIVE, RoleCodes.HR);
        User admin = users.create("sess.admin2@test.com", UserStatus.ACTIVE, RoleCodes.ADMIN);

        mockMvc.perform(post("/api/users/{id}/logout-all", admin.getId())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ADMIN_ACCOUNT_PROTECTED"));
    }
}
