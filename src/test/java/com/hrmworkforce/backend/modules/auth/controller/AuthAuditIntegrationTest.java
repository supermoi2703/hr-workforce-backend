package com.hrmworkforce.backend.modules.auth.controller;

import com.hrmworkforce.backend.modules.audit.entity.AuditLog;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditOutcome;
import com.hrmworkforce.backend.modules.audit.repository.AuditLogRepository;
import com.hrmworkforce.backend.modules.auth.entity.UserSession;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.TestTokens;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class AuthAuditIntegrationTest extends AbstractAuthFlowTest {

    @Autowired
    private AuditLogRepository auditRepository;
    @Autowired
    private TestTokens tokens;

    @Test
    void successfulLoginIsAudited() throws Exception {
        User user = users.create("audit.ok@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        login("audit.ok@test.com", "Password123").andExpect(status().isOk());

        AuditLog log = single(AuditAction.LOGIN_SUCCESS);
        assertThat(log.getOutcome()).isEqualTo(AuditOutcome.SUCCESS);
        assertThat(log.getActorId()).isEqualTo(user.getId());
        assertThat(log.getTargetId()).isEqualTo(user.getId().toString());
        assertThat(log.getTargetLabel()).isEqualTo("audit.ok@test.com");
        assertThat(log.getUserAgent()).isEqualTo("JUnit");
        assertThat(log.getIpAddress()).isEqualTo("127.0.0.1");
        assertThat(log.getMetadata()).contains("method").contains("PASSWORD");
    }

    @Test
    void failedLoginsAreAuditedWithReason() throws Exception {
        User user = users.create("audit.bad@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        users.create("audit.locked@test.com", UserStatus.LOCKED, RoleCodes.EMPLOYEE);

        login("audit.bad@test.com", "WrongPassword1");
        login("Audit.Nobody@test.com", "WrongPassword1");
        login("audit.locked@test.com", "Password123");

        List<AuditLog> failures = all(AuditAction.LOGIN_FAILED);
        assertThat(failures).hasSize(3).allSatisfy(log -> assertThat(log.getOutcome()).isEqualTo(AuditOutcome.FAILURE));
        assertThat(failures).anySatisfy(log -> {
            assertThat(log.getTargetId()).isEqualTo(user.getId().toString());
            assertThat(log.getMetadata()).contains("BAD_PASSWORD");
        });
        assertThat(failures).anySatisfy(log -> {
            assertThat(log.getTargetId()).isNull();
            assertThat(log.getMetadata()).contains("UNKNOWN_EMAIL").contains("audit.nobody@test.com");
        });
        assertThat(failures).anySatisfy(log -> assertThat(log.getMetadata()).contains("LOCKED"));
        assertThat(failures).noneSatisfy(log -> assertThat(log.getMetadata()).containsIgnoringCase("WrongPassword1"));
    }

    @Test
    void lockoutIsAuditedOnceEvenWhenRequestsKeepComing() throws Exception {
        users.create("audit.spam@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        for (int i = 0; i < 8; i++) {
            login("audit.spam@test.com", "WrongPassword1");
        }

        assertThat(all(AuditAction.LOGIN_FAILED)).hasSize(5); // lần 6+ bị 429 trước khi kiểm tra mật khẩu
        AuditLog lockout = single(AuditAction.LOGIN_LOCKED_OUT);
        assertThat(lockout.getMetadata()).contains("EMAIL").contains("retryAfterSeconds");
    }

    @Test
    void logoutAndLogoutAllAreAudited() throws Exception {
        User user = users.create("audit.logout@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        String refreshToken = loginAndGetRefreshToken("audit.logout@test.com");

        logout(refreshToken).andExpect(status().isOk());
        mockMvc.perform(post("/api/auth/logout-all").header(HttpHeaders.AUTHORIZATION, tokens.bearer(user)))
                .andExpect(status().isOk());

        assertThat(single(AuditAction.LOGOUT).getActorId()).isEqualTo(user.getId());
        assertThat(single(AuditAction.LOGOUT_ALL).getTargetId()).isEqualTo(user.getId().toString());
    }

    @Test
    void refreshTokenReuseIsAudited() throws Exception {
        User user = users.create("audit.reuse@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        String oldToken = loginAndGetRefreshToken("audit.reuse@test.com");
        refresh(oldToken).andExpect(status().isOk());
        UserSession rotated = sessionRepository.findByTokenHash(tokenCodec.hash(oldToken)).orElseThrow();
        rotated.setRevokedAt(Instant.now().minus(Duration.ofMinutes(1)));
        sessionRepository.saveAndFlush(rotated);

        refresh(oldToken).andExpect(status().isUnauthorized());

        AuditLog log = single(AuditAction.REFRESH_TOKEN_REUSE_DETECTED);
        assertThat(log.getOutcome()).isEqualTo(AuditOutcome.FAILURE);
        assertThat(log.getTargetId()).isEqualTo(user.getId().toString());
        assertThat(log.getMetadata()).contains(rotated.getFamilyId().toString());
    }

    @Test
    void wrongCurrentPasswordOnChangeIsAudited() throws Exception {
        User user = users.create("audit.change@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        mockMvc.perform(post("/api/auth/password/change")
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(user))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"currentPassword\":\"WrongPassword1\",\"newPassword\":\"NewPass2026\"}"))
                .andExpect(status().isBadRequest());

        AuditLog log = single(AuditAction.PASSWORD_CHANGE_FAILED);
        assertThat(log.getTargetId()).isEqualTo(user.getId().toString());
        assertThat(log.getMetadata()).contains("CURRENT_PASSWORD_INCORRECT").doesNotContain("WrongPassword1");
    }

    private List<AuditLog> all(AuditAction action) {
        return auditRepository.findAll().stream().filter(log -> log.getAction() == action).toList();
    }

    private AuditLog single(AuditAction action) {
        List<AuditLog> logs = all(action);
        assertThat(logs).as(action.name()).hasSize(1);
        return logs.getFirst();
    }
}
