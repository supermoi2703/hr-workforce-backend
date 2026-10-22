package com.hrmworkforce.backend.support;

import com.hrmworkforce.backend.modules.auth.security.JwtService;
import com.hrmworkforce.backend.modules.user.entity.Role;
import com.hrmworkforce.backend.modules.user.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Set;
import java.util.stream.Collectors;

/**
 * Phát access token cho user trong test (không cần gọi /login).
 */
@Component
@RequiredArgsConstructor
public class TestTokens {

    private final JwtService jwtService;

    /** Giá trị header Authorization: "Bearer ...". Có claim eid nếu user đã gắn hồ sơ nhân viên. */
    public String bearer(User user) {
        Set<String> roles = user.getRoles().stream().map(Role::getCode).collect(Collectors.toSet());
        return "Bearer " + jwtService.issueAccessToken(user.getId(), user.getEmail(), roles, user.getEmployeeId())
                .value();
    }
}
