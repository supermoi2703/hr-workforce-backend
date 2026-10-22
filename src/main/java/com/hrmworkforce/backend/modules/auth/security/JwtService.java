package com.hrmworkforce.backend.modules.auth.security;

import lombok.RequiredArgsConstructor;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Phát access token. Token chỉ chứa roles (không chứa permissions) để giữ kích thước nhỏ;
 * permissions được tra từ cache theo role ở mỗi request.
 * <p>
 * Access token không bị thu hồi tức thì: khóa tài khoản / đổi role có hiệu lực với access token
 * sau tối đa access-token-ttl (15 phút). Refresh token thì bị thu hồi ngay.
 */
@Service
@RequiredArgsConstructor
public class JwtService {

    public static final String CLAIM_EMAIL = "email";
    public static final String CLAIM_ROLES = "roles";
    /** employeeId — chỉ có khi tài khoản đã gắn hồ sơ nhân viên (Admin hệ thống có thể không có). */
    public static final String CLAIM_EMPLOYEE_ID = "eid";

    private final JwtEncoder jwtEncoder;
    private final JwtProperties properties;
    private final Clock clock;

    /** Tài khoản không gắn hồ sơ nhân viên. */
    public IssuedToken issueAccessToken(UUID userId, String email, Set<String> roles) {
        return issueAccessToken(userId, email, roles, null);
    }

    /**
     * @param employeeId null nếu tài khoản chưa gắn hồ sơ. Gắn / đổi hồ sơ có hiệu lực từ lần refresh kế tiếp
     *                   (tối đa access-token-ttl), giống thay đổi role.
     */
    public IssuedToken issueAccessToken(UUID userId, String email, Set<String> roles, UUID employeeId) {
        Instant issuedAt = clock.instant();
        Instant expiresAt = issuedAt.plus(properties.accessTokenTtl());

        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();
        JwtClaimsSet.Builder builder = JwtClaimsSet.builder()
                .issuer(properties.issuer())
                .audience(List.of(properties.audience()))
                .subject(userId.toString())
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .id(UUID.randomUUID().toString())
                .claim(CLAIM_EMAIL, email)
                .claim(CLAIM_ROLES, List.copyOf(roles));
        if (employeeId != null) {
            builder.claim(CLAIM_EMPLOYEE_ID, employeeId.toString());
        }
        JwtClaimsSet claims = builder.build();

        String value = jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new IssuedToken(value, expiresAt);
    }

    public record IssuedToken(String value, Instant expiresAt) {
    }
}
