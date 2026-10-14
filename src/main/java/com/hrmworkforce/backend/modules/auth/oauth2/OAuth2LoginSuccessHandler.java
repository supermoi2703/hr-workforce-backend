package com.hrmworkforce.backend.modules.auth.oauth2;

import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.web.ClientIpResolver;
import com.hrmworkforce.backend.config.AppProperties;
import com.hrmworkforce.backend.modules.auth.security.RefreshTokenCookieService;
import com.hrmworkforce.backend.modules.auth.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Đăng nhập Google thành công → tạo phiên, set cookie refresh_token, redirect về {frontend-url}/auth/callback.
 * Không đưa token lên URL: frontend gọi POST /api/auth/refresh (cookie tự gửi kèm) để lấy access token.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OAuth2LoginSuccessHandler implements AuthenticationSuccessHandler {

    public static final String CALLBACK_PATH = "/auth/callback";

    private final AuthService authService;
    private final RefreshTokenCookieService cookieService;
    private final AppProperties appProperties;
    private final ClientIpResolver clientIpResolver;

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
                                        Authentication authentication) throws IOException {
        if (!(authentication.getPrincipal() instanceof LinkedOidcUser user)) {
            log.error("Unexpected OAuth2 principal type: {}", authentication.getPrincipal().getClass().getName());
            response.sendRedirect(OAuth2LoginFailureHandler.errorUrl(appProperties, ErrorCode.GOOGLE_LOGIN_FAILED));
            return;
        }
        String rawRefreshToken = authService.createSessionForOAuth2(
                user.getUserId(), user.getAccountEmail(), clientIpResolver.resolve(request),
                request.getHeader(HttpHeaders.USER_AGENT));
        response.addHeader(HttpHeaders.SET_COOKIE, cookieService.build(rawRefreshToken).toString());
        response.sendRedirect(appProperties.frontendUrl() + CALLBACK_PATH);
    }
}
