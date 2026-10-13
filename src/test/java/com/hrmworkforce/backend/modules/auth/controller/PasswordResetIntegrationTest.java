package com.hrmworkforce.backend.modules.auth.controller;

import com.hrmworkforce.backend.modules.auth.entity.UserSession;
import com.hrmworkforce.backend.modules.auth.enums.SessionRevokeReason;
import com.hrmworkforce.backend.modules.auth.repository.UserSessionRepository;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractActivationFlowTest;
import com.hrmworkforce.backend.support.TestUserFactory;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PasswordResetIntegrationTest extends AbstractActivationFlowTest {

    private static final String RESET_TEMPLATE = "mail/password-reset-code";
    private static final String CHANGED_TEMPLATE = "mail/password-changed";
    private static final String NEW_PASSWORD = "BrandNewPass1";

    @Autowired
    private UserSessionRepository sessionRepository;

    @Test
    void fullResetFlowRevokesSessionsAndSendsNotification() throws Exception {
        User user = users.create("p5.pw.reset@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        login(user.getEmail(), TestUserFactory.DEFAULT_PASSWORD).andExpect(status().isOk());

        forgot(user.getEmail())
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("If an active account exists, a reset code has been sent to its email"));
        String otp = awaitOtp(user.getEmail(), RESET_TEMPLATE);

        reset(user.getEmail(), otp, NEW_PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Password has been reset, please sign in"));

        List<UserSession> sessions = sessionRepository.findByUserId(user.getId());
        assertThat(sessions).isNotEmpty()
                .allSatisfy(s -> assertThat(s.getRevokedReason()).isEqualTo(SessionRevokeReason.PASSWORD_CHANGED));
        verifyAnyMailSent(user.getEmail(), CHANGED_TEMPLATE);

        login(user.getEmail(), NEW_PASSWORD).andExpect(status().isOk());
        login(user.getEmail(), TestUserFactory.DEFAULT_PASSWORD)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
        // Mã đã dùng xong
        reset(user.getEmail(), otp, "AnotherPass2").andExpect(jsonPath("$.code").value("INVALID_OTP"));
    }

    @Test
    void unknownPendingAndLockedAccountsReceiveNothing() throws Exception {
        users.create("p5.pw.pending@test.com", UserStatus.PENDING, RoleCodes.EMPLOYEE);
        users.create("p5.pw.locked@test.com", UserStatus.LOCKED, RoleCodes.EMPLOYEE);

        for (String email : List.of("p5.pw.ghost@test.com", "p5.pw.pending@test.com", "p5.pw.locked@test.com")) {
            forgot(email).andExpect(status().isOk());
        }

        verifyMailCount("p5.pw.ghost@test.com", RESET_TEMPLATE, 0);
        verifyMailCount("p5.pw.pending@test.com", RESET_TEMPLATE, 0);
        verifyMailCount("p5.pw.locked@test.com", RESET_TEMPLATE, 0);
    }

    @Test
    void wrongCodeIsRejected() throws Exception {
        User user = users.create("p5.pw.wrong@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        forgot(user.getEmail());
        String otp = awaitOtp(user.getEmail(), RESET_TEMPLATE);

        reset(user.getEmail(), otp.equals("000000") ? "111111" : "000000", NEW_PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_OTP"));
        reset(user.getEmail(), otp, NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void reusingCurrentPasswordIsRejectedButCodeStaysValid() throws Exception {
        User user = users.create("p5.pw.reuse@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        forgot(user.getEmail());
        String otp = awaitOtp(user.getEmail(), RESET_TEMPLATE);

        reset(user.getEmail(), otp, TestUserFactory.DEFAULT_PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("PASSWORD_REUSED"));
        reset(user.getEmail(), otp, NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void weakPasswordDoesNotConsumeTheCode() throws Exception {
        User user = users.create("p5.pw.weak@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        forgot(user.getEmail());
        String otp = awaitOtp(user.getEmail(), RESET_TEMPLATE);

        reset(user.getEmail(), otp, "weak")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
        reset(user.getEmail(), otp, NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void activationCodeCannotResetPassword() throws Exception {
        User hr = users.create("p5.pw.hr@test.com", UserStatus.ACTIVE, RoleCodes.HR);
        createUser(tokens.bearer(hr), "{\"email\":\"p5.pw.new@test.com\",\"displayName\":\"New\"}")
                .andExpect(status().isCreated());
        String activationCode = awaitOtp("p5.pw.new@test.com");
        activate("p5.pw.new@test.com", activationCode, "FirstPass123").andExpect(status().isOk());

        reset("p5.pw.new@test.com", activationCode, NEW_PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_OTP"));
    }

    @Test
    void accountWithoutPasswordCanSetOneViaReset() throws Exception {
        User googleOnly = users.create("p5.pw.google@test.com", null, UserStatus.ACTIVE, RoleCodes.EMPLOYEE);
        forgot(googleOnly.getEmail());
        String otp = awaitOtp(googleOnly.getEmail(), RESET_TEMPLATE);

        reset(googleOnly.getEmail(), otp, NEW_PASSWORD).andExpect(status().isOk());
        login(googleOnly.getEmail(), NEW_PASSWORD).andExpect(status().isOk());
    }

    @Test
    void ipLimitReturns429() throws Exception {
        for (int i = 0; i < 20; i++) {
            forgot("p5.pw.flood" + i + "@test.com").andExpect(status().isOk());
        }
        forgot("p5.pw.flood@test.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
    }

    private ResultActions forgot(String email) throws Exception {
        return mockMvc.perform(post("/api/auth/password/forgot")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\"}".formatted(email)));
    }

    private ResultActions reset(String email, String otp, String newPassword) throws Exception {
        return mockMvc.perform(post("/api/auth/password/reset")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"otp\":\"%s\",\"newPassword\":\"%s\"}".formatted(email, otp, newPassword)));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }
}
