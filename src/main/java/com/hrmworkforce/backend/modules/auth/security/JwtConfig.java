package com.hrmworkforce.backend.modules.auth.security;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtAudienceValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.security.MessageDigest;

/**
 * Encoder/decoder JWT ký bằng HS256 với secret dùng chung.
 */
@Configuration
@EnableConfigurationProperties({JwtProperties.class, AuthProperties.class, OtpProperties.class})
public class JwtConfig {

    @Bean
    public JwtEncoder jwtEncoder(JwtProperties properties, OtpProperties otpProperties) {
        ensureDistinctSecrets(properties, otpProperties);
        return NimbusJwtEncoder.withSecretKey(properties.secretKey()).build();
    }

    /**
     * Hai secret phải khác nhau: lộ khóa HMAC của OTP (vd qua dump Redis + dò ngược) không được kéo theo
     * khả năng ký access token. Trùng → không khởi động.
     */
    static void ensureDistinctSecrets(JwtProperties jwt, OtpProperties otp) {
        if (MessageDigest.isEqual(jwt.secretKey().getEncoded(), otp.hmacKey().getEncoded())) {
            throw new IllegalStateException("app.otp.secret must be different from app.jwt.secret");
        }
    }

    /**
     * Kiểm tra: chữ ký HS256, thời hạn (lệch tối đa 60s), issuer và audience.
     */
    @Bean
    public JwtDecoder jwtDecoder(JwtProperties properties) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(properties.secretKey())
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(properties.issuer()),
                new JwtAudienceValidator(properties.audience())));
        return decoder;
    }
}
