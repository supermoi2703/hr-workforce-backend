package com.hrmworkforce.backend.modules.auth.security;

import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.ApiResponseWriter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Trả 401 dạng ApiResponse, phân biệt 3 trường hợp để frontend xử lý đúng:
 * <ul>
 *     <li>TOKEN_EXPIRED: token hết hạn → frontend gọi /api/auth/refresh</li>
 *     <li>INVALID_TOKEN: sai chữ ký / định dạng / issuer / audience → không refresh, đăng xuất</li>
 *     <li>UNAUTHORIZED: không gửi token</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ApiResponseWriter apiResponseWriter;

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "Bearer");
        apiResponseWriter.writeError(response, resolveErrorCode(authException));
    }

    private ErrorCode resolveErrorCode(AuthenticationException exception) {
        if (!(exception instanceof OAuth2AuthenticationException)) {
            return ErrorCode.UNAUTHORIZED;
        }
        return isExpired(exception) ? ErrorCode.TOKEN_EXPIRED : ErrorCode.INVALID_TOKEN;
    }

    private boolean isExpired(Throwable exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            if (cause instanceof JwtValidationException validationException) {
                return validationException.getErrors().stream()
                        .anyMatch(error -> error.getDescription() != null
                                && error.getDescription().contains("expired"));
            }
        }
        return false;
    }
}
