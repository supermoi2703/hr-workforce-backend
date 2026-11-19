package com.hrmworkforce.backend.modules.auth.controller;

import com.hrmworkforce.backend.modules.auth.security.JwtProperties;
import com.hrmworkforce.backend.modules.auth.security.JwtService;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.entity.User;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.repository.RoleRepository;
import com.hrmworkforce.backend.modules.user.repository.UserRepository;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItems;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@Transactional
class AuthControllerIntegrationTest extends AbstractIntegrationTest {

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private RoleRepository roleRepository;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private JwtEncoder jwtEncoder;
    @Autowired
    private JwtProperties jwtProperties;

    @Test
    void meReturnsCurrentUserWithRolesAndPermissions() throws Exception {
        User hr = createUser("hr.me@test.com", "HR Staff", RoleCodes.HR);

        callMe(tokenFor(hr))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.id").value(hr.getId().toString()))
                .andExpect(jsonPath("$.data.email").value("hr.me@test.com"))
                .andExpect(jsonPath("$.data.displayName").value("HR Staff"))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.roles", contains("HR")))
                .andExpect(jsonPath("$.data.permissions",
                        hasItems("user:read", "user:create", "user:update", "user:lock", "role:read")));
    }

    @Test
    void employeeHasAttendanceAndProjectPermissions() throws Exception {
        User employee = createUser("employee.me@test.com", "Employee", RoleCodes.EMPLOYEE);

        callMe(tokenFor(employee))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roles", contains("EMPLOYEE")))
                .andExpect(jsonPath("$.data.permissions", contains("ai:policy-qa", "announcement:read", "attendance:punch", "attendance:read",
                        "project:read")));
    }

    @Test
    void missingTokenReturnsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string(HttpHeaders.WWW_AUTHENTICATE, "Bearer"))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @Test
    void garbageTokenReturnsInvalidToken() throws Exception {
        callMe("not-a-jwt")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }

    @Test
    void expiredTokenReturnsTokenExpired() throws Exception {
        User user = createUser("expired@test.com", "Expired", RoleCodes.EMPLOYEE);
        Clock oneHourAgo = Clock.fixed(Instant.now().minus(Duration.ofHours(1)), ZoneOffset.UTC);
        String token = new JwtService(jwtEncoder, jwtProperties, oneHourAgo)
                .issueAccessToken(user.getId(), user.getEmail(), Set.of(RoleCodes.EMPLOYEE)).value();

        callMe(token)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("TOKEN_EXPIRED"));
    }

    @Test
    void tokenForAnotherAudienceReturnsInvalidToken() throws Exception {
        JwtProperties otherAudience = new JwtProperties(jwtProperties.secret(), jwtProperties.issuer(),
                "another-api", jwtProperties.accessTokenTtl());
        String token = new JwtService(jwtEncoder, otherAudience, Clock.systemUTC())
                .issueAccessToken(UUID.randomUUID(), "x@test.com", Set.of()).value();

        callMe(token)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_TOKEN"));
    }

    @Test
    void validTokenForDeletedUserReturnsNotFound() throws Exception {
        String token = jwtService.issueAccessToken(UUID.randomUUID(), "ghost@test.com", Set.of()).value();

        callMe(token)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("RESOURCE_NOT_FOUND"));
    }

    private ResultActions callMe(String token) throws Exception {
        return mockMvc.perform(get("/api/auth/me").header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private String tokenFor(User user) {
        Set<String> roles = Set.copyOf(user.getRoles().stream().map(r -> r.getCode()).toList());
        return jwtService.issueAccessToken(user.getId(), user.getEmail(), roles).value();
    }

    private User createUser(String email, String displayName, String roleCode) {
        User user = new User();
        user.setEmail(email);
        user.setDisplayName(displayName);
        user.setStatus(UserStatus.ACTIVE);
        user.addRole(roleRepository.findByCode(roleCode).orElseThrow());
        return userRepository.saveAndFlush(user);
    }
}
