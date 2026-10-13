package com.hrmworkforce.backend.modules.auth.security;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpMethod;
import org.springframework.security.oauth2.server.resource.web.BearerTokenResolver;
import org.springframework.security.oauth2.server.resource.web.DefaultBearerTokenResolver;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.security.web.util.matcher.RequestMatcher;

import java.util.Arrays;

/**
 * Tách access token từ header Authorization, NHƯNG bỏ qua header với các endpoint login / refresh / logout.
 * <p>
 * Lý do: BearerTokenAuthenticationFilter kiểm tra header Authorization của MỌI request, kể cả endpoint
 * permitAll(). Nếu frontend (interceptor) gắn kèm access token đã hết hạn khi gọi /refresh, request bị trả
 * 401 TOKEN_EXPIRED trước khi tới controller → không bao giờ refresh được. Các endpoint này không dùng
 * access token (login dùng email/mật khẩu, refresh/logout dùng cookie) nên trả null = coi như không có header.
 */
public class PublicAuthEndpointsBearerTokenResolver implements BearerTokenResolver {

    /** Endpoint công khai (POST) không dùng access token. Thêm endpoint mới ở đây, không chỉ permitAll(). */
    public static final String[] PUBLIC_AUTH_ENDPOINTS = {
            "/api/auth/login",
            "/api/auth/refresh",
            "/api/auth/logout",
            "/api/auth/activation",
            "/api/auth/activation/resend",
            "/api/auth/password/forgot",
            "/api/auth/password/reset"
    };

    private final BearerTokenResolver delegate = new DefaultBearerTokenResolver();
    private final RequestMatcher publicAuthEndpoints = new OrRequestMatcher(
            Arrays.stream(PUBLIC_AUTH_ENDPOINTS)
                    .map(path -> (RequestMatcher) PathPatternRequestMatcher.withDefaults().matcher(HttpMethod.POST, path))
                    .toList());

    @Override
    public String resolve(HttpServletRequest request) {
        if (publicAuthEndpoints.matches(request)) {
            return null;
        }
        return delegate.resolve(request);
    }
}
