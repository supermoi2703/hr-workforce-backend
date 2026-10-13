package com.hrmworkforce.backend.modules.auth.controller;

import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.support.AbstractActivationFlowTest;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ActivationIntegrationTest extends AbstractActivationFlowTest {

    private static final String EMAIL = "p5.newbie@test.com";
    private static final String PASSWORD = "MyOwnPass123";

    @Autowired
    private StringRedisTemplate redis;

    private User hr;

    @BeforeEach
    void setUp() {
        hr = users.create("p5.hr@test.com", UserStatus.ACTIVE, RoleCodes.HR);
    }

    @Test
    void fullFlowCreateActivateThenLogin() throws Exception {
        UUID userId = createPendingUser();
        String otp = awaitOtp(EMAIL);

        activate(EMAIL, otp, PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        assertThat(jdbcTemplate.queryForObject("select status from users where id = ?", String.class, userId))
                .isEqualTo("ACTIVE");
        assertThat(redis.keys("otp:activation:*" + userId)).isEmpty();
        login(EMAIL, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void wrongCodeIsRejected() throws Exception {
        createPendingUser();
        String otp = awaitOtp(EMAIL);

        activate(EMAIL, wrongCode(otp), PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_OTP"));
        activate(EMAIL, otp, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void fiveWrongAttemptsDestroyTheCode() throws Exception {
        createPendingUser();
        String otp = awaitOtp(EMAIL);

        for (int i = 0; i < 5; i++) {
            activate(EMAIL, wrongCode(otp), PASSWORD).andExpect(jsonPath("$.code").value("INVALID_OTP"));
        }
        activate(EMAIL, otp, PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_OTP"));
    }

    @Test
    void weakPasswordDoesNotConsumeTheCode() throws Exception {
        createPendingUser();
        String otp = awaitOtp(EMAIL);

        activate(EMAIL, otp, "weak")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("WEAK_PASSWORD"));
        activate(EMAIL, otp, PASSWORD).andExpect(status().isOk());
    }

    @Test
    void unknownEmailAndActiveAccountLookExactlyLikeWrongCode() throws Exception {
        users.create("p5.active@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        String unknown = activate("p5.nobody@test.com", "123456", PASSWORD)
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();
        String active = activate("p5.active@test.com", "123456", PASSWORD)
                .andExpect(status().isBadRequest())
                .andReturn().getResponse().getContentAsString();

        assertThat((String) JsonPath.read(unknown, "$.code")).isEqualTo("INVALID_OTP");
        assertThat((String) JsonPath.read(active, "$.message"))
                .isEqualTo(JsonPath.read(unknown, "$.message"));
    }

    @Test
    void invalidOtpFormatIsValidationError() throws Exception {
        activate(EMAIL, "12ab", PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void publicResendForUnknownEmailReturnsSuccessWithoutSendingMail() throws Exception {
        resendPublic("p5.ghost@test.com")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));
        verifyMailCount("p5.ghost@test.com", 0);
    }

    @Test
    void publicResendDuringCooldownSendsNothingButStillReturnsSuccess() throws Exception {
        createPendingUser();
        awaitOtp(EMAIL);

        resendPublic(EMAIL).andExpect(status().isOk());

        verifyMailCount(EMAIL, 1);
    }

    @Test
    void publicResendAfterCooldownSendsNewCode() throws Exception {
        UUID userId = createPendingUser();
        String first = awaitOtp(EMAIL);
        redis.delete("otp:activation:cooldown:" + userId);

        resendPublic(EMAIL).andExpect(status().isOk());

        verifyMailCount(EMAIL, 2);
        String second = awaitOtp(EMAIL);
        activate(EMAIL, second, PASSWORD).andExpect(status().isOk());
        assertThat(first).matches("\\d{6}");
    }

    @Test
    void hrResendDuringCooldownReturns429() throws Exception {
        UUID userId = createPendingUser();
        awaitOtp(EMAIL);

        mockMvc.perform(post("/api/users/{id}/resend-activation", userId)
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("ACTIVATION_RESEND_TOO_SOON"));

        redis.delete("otp:activation:cooldown:" + userId);
        mockMvc.perform(post("/api/users/{id}/resend-activation", userId)
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isOk());
        verifyMailCount(EMAIL, 2);
    }

    @Test
    void hrResendForActiveAccountIsRejected() throws Exception {
        User active = users.create("p5.active2@test.com", UserStatus.ACTIVE, RoleCodes.EMPLOYEE);

        mockMvc.perform(post("/api/users/{id}/resend-activation", active.getId())
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(hr)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("INVALID_STATUS_TRANSITION"));
    }

    @Test
    void ipLimitReturns429() throws Exception {
        for (int i = 0; i < 20; i++) {
            resendPublic("p5.flood" + i + "@test.com").andExpect(status().isOk());
        }
        resendPublic("p5.flood@test.com")
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("TOO_MANY_REQUESTS"));
    }

    @Test
    void lockingPendingAccountDestroysTheCode() throws Exception {
        User admin = users.create("p5.admin@test.com", UserStatus.ACTIVE, RoleCodes.ADMIN);
        UUID userId = createPendingUser();
        String otp = awaitOtp(EMAIL);

        mockMvc.perform(post("/api/users/{id}/disable", userId)
                        .header(HttpHeaders.AUTHORIZATION, tokens.bearer(admin)))
                .andExpect(status().isOk());

        assertThat(redis.hasKey("otp:activation:" + userId)).isFalse();
        activate(EMAIL, otp, PASSWORD).andExpect(jsonPath("$.code").value("INVALID_OTP"));
    }

    @Test
    void publicEndpointsIgnoreStaleBearerToken() throws Exception {
        createPendingUser();
        String otp = awaitOtp(EMAIL);

        mockMvc.perform(post("/api/auth/activation")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer expired.or.garbage")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"%s\",\"otp\":\"%s\",\"password\":\"%s\"}".formatted(EMAIL, otp, PASSWORD)))
                .andExpect(status().isOk());
    }

    private UUID createPendingUser() throws Exception {
        String body = createUser(tokens.bearer(hr), "{\"email\":\"%s\",\"displayName\":\"Newbie\"}".formatted(EMAIL))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        return UUID.fromString(JsonPath.read(body, "$.data.id"));
    }

    private org.springframework.test.web.servlet.ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(email, password)));
    }

    private static String wrongCode(String otp) {
        return otp.equals("000000") ? "111111" : "000000";
    }
}
