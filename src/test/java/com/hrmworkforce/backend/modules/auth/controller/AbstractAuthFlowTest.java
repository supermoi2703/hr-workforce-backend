package com.hrmworkforce.backend.modules.auth.controller;

import com.hrmworkforce.backend.modules.auth.repository.UserSessionRepository;
import com.hrmworkforce.backend.modules.auth.security.JwtProperties;
import com.hrmworkforce.backend.modules.auth.security.JwtService;
import com.hrmworkforce.backend.modules.auth.security.RefreshTokenCodec;
import com.hrmworkforce.backend.modules.auth.security.RefreshTokenCookieService;
import com.hrmworkforce.backend.support.AbstractIntegrationTest;
import com.hrmworkforce.backend.support.TestUserFactory;
import jakarta.servlet.http.Cookie;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * Helper chung cho các test luồng login / refresh / logout.
 */
@Transactional
abstract class AbstractAuthFlowTest extends AbstractIntegrationTest {

    static final String ALLOWED_ORIGIN = "http://localhost:5173";

    @Autowired
    TestUserFactory users;
    @Autowired
    UserSessionRepository sessionRepository;
    @Autowired
    RefreshTokenCodec tokenCodec;
    @Autowired
    JwtEncoder jwtEncoder;
    @Autowired
    JwtProperties jwtProperties;

    /**
     * Header "Bearer ..." chứa access token ĐÃ HẾT HẠN (phát từ 1 giờ trước) — mô phỏng frontend có interceptor
     * gắn token cũ vào mọi request.
     */
    String expiredBearer() {
        Clock oneHourAgo = Clock.fixed(Instant.now().minus(Duration.ofHours(1)), ZoneOffset.UTC);
        return "Bearer " + new JwtService(jwtEncoder, jwtProperties, oneHourAgo)
                .issueAccessToken(UUID.randomUUID(), "old@test.com", Set.of()).value();
    }

    ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .header(HttpHeaders.USER_AGENT, "JUnit")
                .content("""
                        {"email": "%s", "password": "%s"}
                        """.formatted(email, password)));
    }

    /** Đăng nhập thành công và trả refresh token gốc lấy từ cookie. */
    String loginAndGetRefreshToken(String email) throws Exception {
        MvcResult result = login(email, TestUserFactory.DEFAULT_PASSWORD).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        return refreshTokenFrom(result);
    }

    ResultActions refresh(String refreshToken) throws Exception {
        return mockMvc.perform(post("/api/auth/refresh")
                .header(HttpHeaders.ORIGIN, ALLOWED_ORIGIN)
                .cookie(refreshCookie(refreshToken)));
    }

    ResultActions logout(String refreshToken) throws Exception {
        return mockMvc.perform(post("/api/auth/logout")
                .header(HttpHeaders.ORIGIN, ALLOWED_ORIGIN)
                .cookie(refreshCookie(refreshToken)));
    }

    static String refreshTokenFrom(MvcResult result) {
        Cookie cookie = result.getResponse().getCookie(RefreshTokenCookieService.COOKIE_NAME);
        assertThat(cookie).as("refresh_token cookie").isNotNull();
        return cookie.getValue();
    }

    static Cookie refreshCookie(String value) {
        return new Cookie(RefreshTokenCookieService.COOKIE_NAME, value);
    }
}
