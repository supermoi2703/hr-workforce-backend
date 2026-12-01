package com.hrmworkforce.backend.config;

import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.ApiResponseWriter;
import com.hrmworkforce.backend.common.web.ClientIpResolver;
import com.hrmworkforce.backend.infrastructure.redis.RedisRateLimiter;
import com.hrmworkforce.backend.modules.attendance.security.KioskDeviceAuthenticationFilter;
import com.hrmworkforce.backend.modules.attendance.service.KioskDeviceService;
import com.hrmworkforce.backend.modules.auth.oauth2.GoogleOidcUserService;
import com.hrmworkforce.backend.modules.auth.oauth2.OAuth2AuthorizationRateLimitFilter;
import com.hrmworkforce.backend.modules.auth.oauth2.OAuth2LoginFailureHandler;
import com.hrmworkforce.backend.modules.auth.oauth2.OAuth2LoginSuccessHandler;
import com.hrmworkforce.backend.modules.auth.oauth2.RedisAuthorizationRequestRepository;
import com.hrmworkforce.backend.modules.auth.security.AuthProperties;
import com.hrmworkforce.backend.modules.auth.security.JwtToUserAuthenticationConverter;
import com.hrmworkforce.backend.modules.auth.security.PublicAuthEndpointsBearerTokenResolver;
import com.hrmworkforce.backend.modules.auth.security.RestAuthenticationEntryPoint;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.RequestCacheConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.web.DefaultOAuth2AuthorizationRequestResolver;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestCustomizers;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestResolver;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import org.springframework.security.web.header.writers.DelegatingRequestMatcherHeaderWriter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.time.Duration;
import java.util.List;

/**
 * Mô hình xác thực:
 * <ul>
 *     <li>Access token (JWT, HS256) gửi qua header {@code Authorization: Bearer}; frontend giữ trong bộ nhớ.</li>
 *     <li>Refresh token nằm trong cookie HttpOnly {@code Path=/api/auth}, {@code SameSite=Strict} (P3).</li>
 *     <li>Toàn bộ API stateless, không tạo HttpSession.</li>
 * </ul>
 * CSRF tắt: trình duyệt không tự gửi header Authorization nên API không bị CSRF.
 * Các endpoint đọc cookie refresh (/refresh, /logout) được bảo vệ bằng SameSite=Strict + kiểm tra Origin (P3).
 */
@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@EnableConfigurationProperties(CorsProperties.class)
@RequiredArgsConstructor
public class SecurityConfig {

    private static final String[] PUBLIC_ENDPOINTS = {
            "/actuator/health",
            "/actuator/info",
            "/swagger-ui.html",
            "/swagger-ui/**",
            "/v3/api-docs/**",
            // Bắt tay WebSocket thông báo (1.7): trình duyệt không gửi được header Authorization ở đây, nên xác thực ở
            // frame STOMP CONNECT (notification/realtime/StompAuthInterceptor)
            "/ws"
    };

    /** Luồng đăng nhập Google do trình duyệt điều hướng (GET), Spring xử lý. */
    private static final String[] OAUTH2_ENDPOINTS = {
            OAuth2AuthorizationRequestRedirectFilter.DEFAULT_AUTHORIZATION_REQUEST_BASE_URI + "/**",
            "/login/oauth2/code/**"
    };

    private final RolePermissionService rolePermissionService;
    private final RestAuthenticationEntryPoint restAuthenticationEntryPoint;
    private final ApiResponseWriter apiResponseWriter;
    private final AppProperties appProperties;
    private final RedisAuthorizationRequestRepository authorizationRequestRepository;
    private final GoogleOidcUserService googleOidcUserService;
    private final OAuth2LoginSuccessHandler oauth2LoginSuccessHandler;
    static final String PERMISSIONS_POLICY = "camera=(), microphone=(), geolocation=()";
    static final String API_CONTENT_SECURITY_POLICY = "default-src 'none'; frame-ancestors 'none'";

    private final OAuth2LoginFailureHandler oauth2LoginFailureHandler;
    private final RedisRateLimiter redisRateLimiter;
    private final ClientIpResolver clientIpResolver;
    private final AuthProperties authProperties;

    @Bean
    @Order(1)
    public SecurityFilterChain kioskSecurityFilterChain(HttpSecurity http, KioskDeviceService devices) throws Exception {
        var paths = PathPatternRequestMatcher.withDefaults();
        var pairing = paths.matcher(HttpMethod.POST, "/api/kiosk/pair");
        var scans = new OrRequestMatcher(paths.matcher(HttpMethod.POST, "/api/kiosk/scans"),
                paths.matcher(HttpMethod.POST, "/api/kiosk/scans/{confirmationId}/confirmation"));
        return http.securityMatcher(new OrRequestMatcher(pairing, scans))
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> {})
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(RequestCacheConfigurer::disable)
                .headers(headers -> headers.referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER))
                        .permissionsPolicyHeader(permissions -> permissions.policy(PERMISSIONS_POLICY))
                        .addHeaderWriter(new StaticHeadersWriter("Content-Security-Policy", API_CONTENT_SECURITY_POLICY)))
                .authorizeHttpRequests(auth -> auth.requestMatchers(pairing).permitAll().anyRequest().authenticated())
                .addFilterBefore(new KioskDeviceAuthenticationFilter(devices, scans), AnonymousAuthenticationFilter.class)
                .exceptionHandling(ex -> ex.authenticationEntryPoint(restAuthenticationEntryPoint)
                        .accessDeniedHandler((request, response, denied) ->
                                apiResponseWriter.writeError(response, ErrorCode.FORBIDDEN)))
                .build();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   ClientRegistrationRepository clientRegistrationRepository)
            throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> {
                })
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .requestCache(RequestCacheConfigurer::disable)
                // Mặc định của Spring đã có X-Content-Type-Options, X-Frame-Options, Cache-Control: no-store,
                // HSTS (chỉ khi request là https). Bổ sung thêm:
                .headers(headers -> headers
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.NO_REFERRER))
                        // Sau này chấm công bằng khuôn mặt cần camera → phải mở lại camera=(self)
                        .permissionsPolicyHeader(permissions -> permissions.policy(PERMISSIONS_POLICY))
                        // CSP chặt chỉ cho API trả JSON; không áp cho Swagger UI (cần script/style)
                        .addHeaderWriter(new DelegatingRequestMatcherHeaderWriter(
                                PathPatternRequestMatcher.withDefaults().matcher("/api/**"),
                                new StaticHeadersWriter("Content-Security-Policy", API_CONTENT_SECURITY_POLICY))))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(PUBLIC_ENDPOINTS).permitAll()
                        .requestMatchers(HttpMethod.GET, OAUTH2_ENDPOINTS).permitAll()
                        .requestMatchers(HttpMethod.POST, PublicAuthEndpointsBearerTokenResolver.PUBLIC_AUTH_ENDPOINTS)
                        .permitAll()
                        .anyRequest().authenticated())
                // permitAll() KHÔNG ngăn BearerTokenAuthenticationFilter kiểm tra header Authorization:
                // resolver này bỏ qua header ở login/refresh/logout để token hết hạn không chặn các endpoint đó.
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .bearerTokenResolver(new PublicAuthEndpointsBearerTokenResolver())
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(
                                new JwtToUserAuthenticationConverter(rolePermissionService)))
                        .authenticationEntryPoint(restAuthenticationEntryPoint))
                // Đăng nhập Google: Authorization Code + PKCE + OIDC nonce; state lưu Redis (không HttpSession).
                // loginPage trỏ về frontend để Spring không sinh trang /login mặc định; entry point JSON
                // ở exceptionHandling vẫn được ưu tiên → API trả 401 JSON, không redirect sang Google.
                .oauth2Login(oauth2 -> oauth2
                        .loginPage(appProperties.frontendUrl() + OAuth2LoginFailureHandler.LOGIN_PATH)
                        .authorizationEndpoint(endpoint -> endpoint
                                .authorizationRequestRepository(authorizationRequestRepository)
                                .authorizationRequestResolver(pkceAuthorizationRequestResolver(
                                        clientRegistrationRepository)))
                        .userInfoEndpoint(userInfo -> userInfo.oidcUserService(googleOidcUserService))
                        .successHandler(oauth2LoginSuccessHandler)
                        .failureHandler(oauth2LoginFailureHandler))
                // Chặn spam bắt đầu đăng nhập Google TRƯỚC khi Spring ghi state vào Redis
                .addFilterBefore(new OAuth2AuthorizationRateLimitFilter(redisRateLimiter, clientIpResolver,
                                appProperties, authProperties.loginLimit().oauth2AuthorizePerMinute()),
                        OAuth2AuthorizationRequestRedirectFilter.class)
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(restAuthenticationEntryPoint)
                        .accessDeniedHandler((request, response, accessDeniedException) ->
                                apiResponseWriter.writeError(response, ErrorCode.FORBIDDEN)));
        return http.build();
    }

    /** PKCE bật tường minh (Google client là confidential nên Spring mặc định không thêm code_challenge). */
    private static OAuth2AuthorizationRequestResolver pkceAuthorizationRequestResolver(
            ClientRegistrationRepository clientRegistrationRepository) {
        DefaultOAuth2AuthorizationRequestResolver resolver = new DefaultOAuth2AuthorizationRequestResolver(
                clientRegistrationRepository,
                OAuth2AuthorizationRequestRedirectFilter.DEFAULT_AUTHORIZATION_REQUEST_BASE_URI);
        // prompt=select_account: luôn cho người dùng chọn tài khoản Google, không tự dùng tài khoản đang đăng nhập
        resolver.setAuthorizationRequestCustomizer(OAuth2AuthorizationRequestCustomizers.withPkce()
                .andThen(builder -> builder.additionalParameters(params -> params.put("prompt", "select_account"))));
        return resolver;
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(CorsProperties corsProperties) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(corsProperties.allowedOrigins());
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE,
                KioskDeviceAuthenticationFilter.TOKEN_HEADER));
        config.setAllowCredentials(true); // cần để trình duyệt gửi cookie refresh_token
        config.setMaxAge(Duration.ofHours(1));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }
}
