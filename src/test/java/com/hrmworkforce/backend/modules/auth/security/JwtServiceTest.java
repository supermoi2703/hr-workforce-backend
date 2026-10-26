package com.hrmworkforce.backend.modules.auth.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidationException;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Unit test (không cần Spring): phát token bằng JwtService và decode lại bằng JwtDecoder của JwtConfig.
 */
class JwtServiceTest {

    private static final String SECRET = base64("unit-test-secret-that-is-definitely-longer-than-32-bytes");
    private static final String OTHER_SECRET = base64("another-unit-test-secret-also-longer-than-32-bytes!!");

    private final JwtConfig jwtConfig = new JwtConfig();
    private final JwtProperties properties = properties(SECRET, "hr-workforce-api");

    @Test
    void issuedTokenContainsExpectedClaims() {
        UUID userId = UUID.randomUUID();
        Instant now = Instant.now();
        JwtService jwtService = jwtService(properties, Clock.fixed(now, ZoneOffset.UTC));

        JwtService.IssuedToken token = jwtService.issueAccessToken(userId, "hr@test.com", Set.of("HR"));
        Jwt jwt = decoder(properties).decode(token.value());

        assertThat(jwt.getSubject()).isEqualTo(userId.toString());
        assertThat(jwt.getClaimAsString("iss")).isEqualTo("hr-workforce");
        assertThat(jwt.getAudience()).containsExactly("hr-workforce-api");
        assertThat(jwt.getClaimAsString(JwtService.CLAIM_EMAIL)).isEqualTo("hr@test.com");
        assertThat(jwt.getClaimAsStringList(JwtService.CLAIM_ROLES)).containsExactly("HR");
        assertThat(jwt.getId()).isNotBlank();
        assertThat(jwt.getHeaders()).containsEntry("alg", "HS256");
        assertThat(Duration.between(now, token.expiresAt())).isEqualTo(Duration.ofMinutes(15));
    }

    @Test
    void employeeIdClaimIsPresentOnlyWhenLinked() {
        JwtService jwtService = jwtService(properties, Clock.systemUTC());
        UUID employeeId = UUID.randomUUID();

        Jwt linked = decoder(properties).decode(jwtService
                .issueAccessToken(UUID.randomUUID(), "e@test.com", Set.of("EMPLOYEE"), employeeId).value());
        Jwt notLinked = decoder(properties).decode(jwtService
                .issueAccessToken(UUID.randomUUID(), "admin@test.com", Set.of("ADMIN")).value());

        assertThat(linked.getClaimAsString(JwtService.CLAIM_EMPLOYEE_ID)).isEqualTo(employeeId.toString());
        assertThat(notLinked.hasClaim(JwtService.CLAIM_EMPLOYEE_ID)).isFalse();
    }

    @Test
    void expiredTokenIsRejected() {
        Clock oneHourAgo = Clock.fixed(Instant.now().minus(Duration.ofHours(1)), ZoneOffset.UTC);
        String token = jwtService(properties, oneHourAgo)
                .issueAccessToken(UUID.randomUUID(), "a@test.com", Set.of()).value();

        assertThatThrownBy(() -> decoder(properties).decode(token))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void tokenSignedWithAnotherSecretIsRejected() {
        String token = jwtService(properties(OTHER_SECRET, "hr-workforce-api"), Clock.systemUTC())
                .issueAccessToken(UUID.randomUUID(), "a@test.com", Set.of()).value();

        assertThatThrownBy(() -> decoder(properties).decode(token))
                .isInstanceOf(BadJwtException.class);
    }

    @Test
    void tokenWithWrongAudienceIsRejected() {
        String token = jwtService(properties(SECRET, "another-api"), Clock.systemUTC())
                .issueAccessToken(UUID.randomUUID(), "a@test.com", Set.of()).value();

        assertThatThrownBy(() -> decoder(properties).decode(token))
                .isInstanceOf(JwtValidationException.class)
                .hasMessageContaining("aud");
    }

    @Test
    void secretShorterThan32BytesIsRejectedAtStartup() {
        assertThatThrownBy(() -> properties(base64("too-short-secret"), "hr-workforce-api"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("at least 32 bytes");
    }

    @Test
    void secretThatIsNotBase64IsRejected() {
        assertThatThrownBy(() -> properties("not base64 !!!", "hr-workforce-api"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Base64");
    }

    private JwtService jwtService(JwtProperties props, Clock clock) {
        return new JwtService(jwtConfig.jwtEncoder(props, OTP_PROPERTIES), props, clock);
    }

    /** Secret OTP khác mọi secret JWT trong test (jwtEncoder từ chối secret trùng nhau). */
    private static final OtpProperties OTP_PROPERTIES = new OtpProperties(
            "b3RwLXNlY3JldC1vbmx5LWZvci1qd3Qtc2VydmljZS10ZXN0LWRpZmZlcmVudA==",
            Duration.ofMinutes(5), 5, Duration.ofSeconds(60), 5, 20);

    private JwtDecoder decoder(JwtProperties props) {
        return jwtConfig.jwtDecoder(props);
    }

    private static JwtProperties properties(String secret, String audience) {
        return new JwtProperties(secret, "hr-workforce", audience, Duration.ofMinutes(15));
    }

    private static String base64(String value) {
        return Base64.getEncoder().encodeToString(value.getBytes());
    }
}
