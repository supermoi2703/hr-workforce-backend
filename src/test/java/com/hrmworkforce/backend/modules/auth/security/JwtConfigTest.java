package com.hrmworkforce.backend.modules.auth.security;

import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtConfigTest {

    private static final String SECRET_A = "dGVzdC1vbmx5LWhzMjU2LXNlY3JldC1mb3ItaHItd29ya2ZvcmNlLWludGVncmF0aW9uLXRlc3RzISE=";
    private static final String SECRET_B = "dGVzdC1vbmx5LW90cC1obWFjLXNlY3JldC1mb3ItaHItd29ya2ZvcmNlLXRlc3RzIQ==";

    @Test
    void sameSecretForJwtAndOtpIsRejected() {
        assertThatThrownBy(() -> JwtConfig.ensureDistinctSecrets(jwt(SECRET_A), otp(SECRET_A)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("app.otp.secret must be different from app.jwt.secret");
    }

    @Test
    void differentSecretsAreAccepted() {
        assertThatCode(() -> JwtConfig.ensureDistinctSecrets(jwt(SECRET_A), otp(SECRET_B)))
                .doesNotThrowAnyException();
    }

    private static JwtProperties jwt(String secret) {
        return new JwtProperties(secret, "hr-workforce", "hr-workforce-api", Duration.ofMinutes(15));
    }

    private static OtpProperties otp(String secret) {
        return new OtpProperties(secret, Duration.ofMinutes(5), 5, Duration.ofSeconds(60), 5, 20);
    }
}
