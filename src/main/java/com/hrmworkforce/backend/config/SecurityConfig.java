package com.hrmworkforce.backend.config;

import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.ApiResponseWriter;
import com.hrmworkforce.backend.modules.auth.security.JwtToUserAuthenticationConverter;
import com.hrmworkforce.backend.modules.auth.security.PublicAuthEndpointsBearerTokenResolver;
import com.hrmworkforce.backend.modules.auth.security.RestAuthenticationEntryPoint;
import com.hrmworkforce.backend.modules.user.service.RolePermissionService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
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
            "/v3/api-docs/**"
    };

    private final RolePermissionService rolePermissionService;
    private final RestAuthenticationEntryPoint restAuthenticationEntryPoint;
    private final ApiResponseWriter apiResponseWriter;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .cors(cors -> {
                })
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(PUBLIC_ENDPOINTS).permitAll()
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
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint(restAuthenticationEntryPoint)
                        .accessDeniedHandler((request, response, accessDeniedException) ->
                                apiResponseWriter.writeError(response, ErrorCode.FORBIDDEN)));
        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(CorsProperties corsProperties) {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowedOrigins(corsProperties.allowedOrigins());
        config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        config.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE));
        config.setAllowCredentials(true); // cần để trình duyệt gửi cookie refresh_token
        config.setMaxAge(Duration.ofHours(1));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", config);
        return source;
    }
}
