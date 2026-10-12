package com.hrmworkforce.backend.modules.auth.security;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.config.CorsProperties;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;

import java.net.URI;

/**
 * Chống CSRF cho các endpoint dùng cookie refresh_token (/refresh, /logout):
 * bắt buộc Origin (hoặc Referer nếu thiếu Origin) thuộc app.cors.allowed-origins.
 * Thiếu cả hai → từ chối (Postman/curl phải tự thêm header Origin).
 */
@Component
@RequiredArgsConstructor
public class OriginValidator {

    private final CorsProperties corsProperties;

    public void validate(HttpServletRequest request) {
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (origin == null || origin.isBlank()) {
            origin = originOf(request.getHeader(HttpHeaders.REFERER));
        }
        if (origin == null || !corsProperties.allowedOrigins().contains(origin)) {
            throw new BusinessException(ErrorCode.INVALID_ORIGIN);
        }
    }

    /** "http://localhost:5173/login?x=1" → "http://localhost:5173". */
    private String originOf(String referer) {
        if (referer == null || referer.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(referer);
            if (uri.getScheme() == null || uri.getHost() == null) {
                return null;
            }
            return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() == -1 ? "" : ":" + uri.getPort());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
