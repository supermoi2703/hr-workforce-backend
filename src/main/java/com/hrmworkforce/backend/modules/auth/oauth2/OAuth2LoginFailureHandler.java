package com.hrmworkforce.backend.modules.auth.oauth2;

import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.config.AppProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Đăng nhập Google thất bại → redirect {frontend-url}/login?error=CODE.
 * Chỉ đưa lên URL các mã trong danh sách cho phép; message lỗi gốc chỉ ghi log.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OAuth2LoginFailureHandler implements AuthenticationFailureHandler {

    public static final String LOGIN_PATH = "/login";

    private static final Map<String, ErrorCode> EXPOSED_ERRORS = Set.of(
                    ErrorCode.ACCOUNT_NOT_FOUND,
                    ErrorCode.ACCOUNT_NOT_ACTIVATED,
                    ErrorCode.ACCOUNT_LOCKED,
                    ErrorCode.ACCOUNT_DISABLED,
                    ErrorCode.GOOGLE_EMAIL_NOT_VERIFIED,
                    ErrorCode.GOOGLE_ACCOUNT_CONFLICT,
                    ErrorCode.TOO_MANY_REQUESTS)
            .stream()
            .collect(Collectors.toUnmodifiableMap(ErrorCode::getCode, Function.identity()));

    private final AppProperties appProperties;

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
                                        AuthenticationException exception) throws IOException {
        ErrorCode errorCode = resolve(exception);
        if (errorCode == ErrorCode.GOOGLE_LOGIN_FAILED) {
            log.warn("Google login failed: {}", exception.getMessage());
        } else {
            log.info("Google login rejected: {}", errorCode.getCode());
        }
        response.sendRedirect(errorUrl(appProperties, errorCode));
    }

    static ErrorCode resolve(AuthenticationException exception) {
        if (exception instanceof OAuth2AuthenticationException oauth2Exception) {
            String code = oauth2Exception.getError().getErrorCode();
            if (OAuth2ErrorCodes.ACCESS_DENIED.equals(code)) {
                return ErrorCode.GOOGLE_LOGIN_CANCELLED; // người dùng bấm Hủy ở màn hình Google
            }
            ErrorCode exposed = EXPOSED_ERRORS.get(code);
            if (exposed != null) {
                return exposed;
            }
        }
        return ErrorCode.GOOGLE_LOGIN_FAILED;
    }

    public static String errorUrl(AppProperties appProperties, ErrorCode errorCode) {
        return appProperties.frontendUrl() + LOGIN_PATH + "?error=" + errorCode.getCode();
    }
}
