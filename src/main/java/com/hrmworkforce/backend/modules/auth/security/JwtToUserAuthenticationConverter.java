package com.hrmworkforce.backend.modules.auth.security;

import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Chuyển Jwt đã kiểm tra chữ ký/thời hạn thành {@link UserAuthenticationToken}.
 * Authorities = ROLE_&lt;role&gt; cho mỗi role + mọi permission của các role đó (tra từ cache).
 * Không kiểm tra trạng thái tài khoản ở mỗi request (stateless): khóa tài khoản có hiệu lực với access token
 * sau tối đa 15 phút; refresh token bị thu hồi ngay.
 * <p>
 * Cố ý KHÔNG là @Component: Spring MVC tự đăng ký mọi bean Converter vào conversion service của MVC.
 * Được tạo trong SecurityConfig.
 */
@RequiredArgsConstructor
public class JwtToUserAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    private static final String ROLE_PREFIX = "ROLE_";

    private final RolePermissionService rolePermissionService;

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        UUID userId = parseUserId(jwt.getSubject());
        List<String> roleClaim = jwt.getClaimAsStringList(JwtService.CLAIM_ROLES);
        Set<String> roles = roleClaim == null ? Set.of() : new TreeSet<>(roleClaim);
        Set<String> permissions = new TreeSet<>(rolePermissionService.getPermissionCodes(roles));

        AuthenticatedUser principal = new AuthenticatedUser(
                userId, jwt.getClaimAsString(JwtService.CLAIM_EMAIL), roles, permissions,
                parseEmployeeId(jwt.getClaimAsString(JwtService.CLAIM_EMPLOYEE_ID)));

        List<GrantedAuthority> authorities = new ArrayList<>(roles.size() + permissions.size());
        roles.forEach(role -> authorities.add(new SimpleGrantedAuthority(ROLE_PREFIX + role)));
        permissions.forEach(permission -> authorities.add(new SimpleGrantedAuthority(permission)));

        return new UserAuthenticationToken(principal, jwt, authorities);
    }

    /** Claim không bắt buộc (tài khoản chưa gắn hồ sơ); có mà sai định dạng thì token không hợp lệ. */
    private UUID parseEmployeeId(String claim) {
        if (claim == null) {
            return null;
        }
        try {
            return UUID.fromString(claim);
        } catch (IllegalArgumentException ex) {
            throw new InvalidBearerTokenException("Invalid token employee id");
        }
    }

    private UUID parseUserId(String subject) {
        try {
            return UUID.fromString(subject);
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new InvalidBearerTokenException("Invalid token subject");
        }
    }
}
