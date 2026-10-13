package com.hrmworkforce.backend.modules.auth.controller;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.auth.dto.response.SessionResponse;
import com.hrmworkforce.backend.modules.auth.entity.UserSession;
import com.hrmworkforce.backend.modules.auth.enums.SessionRevokeReason;
import com.hrmworkforce.backend.modules.auth.security.RefreshTokenCookieService;
import com.hrmworkforce.backend.modules.auth.service.SessionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * "Thiết bị đang đăng nhập" của chính user. Cookie refresh_token (Path=/api/auth) được gửi kèm
 * nên đánh dấu được phiên hiện tại.
 */
@Tag(name = "Sessions")
@RestController
@RequestMapping("/api/auth/sessions")
@RequiredArgsConstructor
public class SessionController {

    private final SessionService sessionService;

    @Operation(summary = "List my active sessions (devices)")
    @GetMapping
    public ApiResponse<List<SessionResponse>> mySessions(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @CookieValue(name = RefreshTokenCookieService.COOKIE_NAME, required = false) String refreshToken) {
        String currentHash = refreshToken == null || refreshToken.isBlank()
                ? null : sessionService.hashToken(refreshToken);
        return ApiResponse.ok(toResponses(sessionService.listActive(currentUser.userId()), currentHash));
    }

    @Operation(summary = "Sign out one of my sessions (device)")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> revoke(@AuthenticationPrincipal AuthenticatedUser currentUser, @PathVariable UUID id) {
        if (!sessionService.revokeOwnSession(currentUser.userId(), id, SessionRevokeReason.LOGOUT)) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Session not found");
        }
        return ApiResponse.ok(null);
    }

    static List<SessionResponse> toResponses(List<UserSession> sessions, String currentTokenHash) {
        return sessions.stream()
                .map(s -> new SessionResponse(
                        s.getId(),
                        s.getIpAddress(),
                        s.getUserAgent(),
                        s.getLastUsedAt() != null ? s.getLastUsedAt() : s.getCreatedAt(),
                        s.getExpiresAt(),
                        s.getTokenHash().equals(currentTokenHash)))
                .toList();
    }
}
