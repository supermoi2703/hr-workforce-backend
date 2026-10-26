package com.hrmworkforce.backend.modules.auth.oauth2;

import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.web.ClientIpResolver;
import com.hrmworkforce.backend.config.AppProperties;
import com.hrmworkforce.backend.infrastructure.redis.RedisRateLimiter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpMethod;
import org.springframework.security.oauth2.client.web.OAuth2AuthorizationRequestRedirectFilter;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Duration;

/**
 * Giới hạn số lần bắt đầu đăng nhập Google theo IP: mỗi GET /oauth2/authorization/** ghi một key Redis
 * sống 5 phút, không giới hạn thì bị spam để làm đầy Redis.
 * Vượt giới hạn → redirect {frontend-url}/login?error=TOO_MANY_REQUESTS (trình duyệt điều hướng, không phải API).
 * <p>
 * KHÔNG khai báo @Component: bean Filter sẽ bị servlet container đăng ký thêm một lần ngoài security chain.
 */
@Slf4j
public class OAuth2AuthorizationRateLimitFilter extends OncePerRequestFilter {

    private static final String KEY_PREFIX = "ratelimit:oauth2-authorize:ip:";
    private static final String PATH_PREFIX =
            OAuth2AuthorizationRequestRedirectFilter.DEFAULT_AUTHORIZATION_REQUEST_BASE_URI + "/";
    private static final Duration MINUTE = Duration.ofMinutes(1);

    private final RedisRateLimiter rateLimiter;
    private final ClientIpResolver clientIpResolver;
    private final AppProperties appProperties;
    private final int limitPerMinute;

    public OAuth2AuthorizationRateLimitFilter(RedisRateLimiter rateLimiter, ClientIpResolver clientIpResolver,
                                              AppProperties appProperties, int limitPerMinute) {
        this.rateLimiter = rateLimiter;
        this.clientIpResolver = clientIpResolver;
        this.appProperties = appProperties;
        this.limitPerMinute = limitPerMinute;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !HttpMethod.GET.matches(request.getMethod())
                || !request.getRequestURI().startsWith(request.getContextPath() + PATH_PREFIX);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String key = KEY_PREFIX + ClientIpResolver.rateLimitBucket(clientIpResolver.resolve(request));
        boolean allowed;
        try {
            allowed = rateLimiter.tryAcquire(key, limitPerMinute, MINUTE);
        } catch (DataAccessException ex) {
            log.warn("OAuth2 authorization rate limit skipped, Redis unavailable: {}", ex.getMessage());
            allowed = true;
        }
        if (!allowed) {
            log.info("Too many Google login attempts from {}", clientIpResolver.resolve(request));
            response.sendRedirect(OAuth2LoginFailureHandler.errorUrl(appProperties, ErrorCode.TOO_MANY_REQUESTS));
            return;
        }
        chain.doFilter(request, response);
    }
}
