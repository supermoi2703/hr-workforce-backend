package com.hrmworkforce.backend.modules.auth.controller;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.auth.dto.request.LoginRequest;
import com.hrmworkforce.backend.modules.auth.dto.response.AuthResponse;
import com.hrmworkforce.backend.modules.auth.dto.response.MeResponse;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.common.web.ClientIpResolver;
import com.hrmworkforce.backend.modules.auth.security.OriginValidator;
import com.hrmworkforce.backend.modules.auth.security.RefreshTokenCookieService;
import com.hrmworkforce.backend.modules.auth.service.AuthResult;
import com.hrmworkforce.backend.modules.auth.service.AuthService;
import com.hrmworkforce.backend.modules.user.dto.response.UserResponse;
import com.hrmworkforce.backend.modules.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Set;

@Tag(name = "Auth")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    /** Lỗi refresh mà cookie hiện tại vẫn có thể dùng tiếp → không xóa cookie. */
    private static final Set<ErrorCode> KEEP_COOKIE_ERRORS = Set.of(
            ErrorCode.REFRESH_TOKEN_ROTATED, ErrorCode.INVALID_ORIGIN);

    private final AuthService authService;
    private final UserService userService;
    private final RefreshTokenCookieService cookieService;
    private final OriginValidator originValidator;
    private final ClientIpResolver clientIpResolver;

    @Operation(summary = "Login with email and password; refresh token is set as an HttpOnly cookie")
    @PostMapping("/login")
    public ResponseEntity<ApiResponse<AuthResponse>> login(@Valid @RequestBody LoginRequest request,
                                                           HttpServletRequest httpRequest) {
        AuthResult result = authService.login(request, clientIp(httpRequest), userAgent(httpRequest));
        return withRefreshCookie(result);
    }

    @Operation(summary = "Rotate the refresh token cookie and issue a new access token (requires Origin header)")
    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<AuthResponse>> refresh(
            @CookieValue(name = RefreshTokenCookieService.COOKIE_NAME, required = false) String refreshToken,
            HttpServletRequest httpRequest, HttpServletResponse httpResponse) {
        originValidator.validate(httpRequest);
        try {
            AuthResult result = authService.refresh(refreshToken, clientIp(httpRequest), userAgent(httpRequest));
            return withRefreshCookie(result);
        } catch (BusinessException ex) {
            // Cookie không còn dùng được → xóa luôn để frontend không gửi lại
            if (!KEEP_COOKIE_ERRORS.contains(ex.getErrorCode())) {
                httpResponse.addHeader(HttpHeaders.SET_COOKIE, cookieService.clear().toString());
            }
            throw ex;
        }
    }

    @Operation(summary = "Logout the current session (requires Origin header); always clears the cookie")
    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(
            @CookieValue(name = RefreshTokenCookieService.COOKIE_NAME, required = false) String refreshToken,
            HttpServletRequest httpRequest) {
        originValidator.validate(httpRequest);
        authService.logout(refreshToken);
        return clearCookie();
    }

    @Operation(summary = "Logout from all devices")
    @PostMapping("/logout-all")
    public ResponseEntity<ApiResponse<Void>> logoutAll(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        authService.logoutAll(currentUser);
        return clearCookie();
    }

    @Operation(summary = "Get the current user's profile, roles and permissions")
    @GetMapping("/me")
    public ApiResponse<MeResponse> me(@AuthenticationPrincipal AuthenticatedUser currentUser) {
        UserResponse user = userService.getById(currentUser.userId());
        return ApiResponse.ok(new MeResponse(
                user.id(),
                user.email(),
                user.displayName(),
                user.status(),
                user.roles(),
                currentUser.permissions(),
                currentUser.employeeId()));
    }

    private ResponseEntity<ApiResponse<AuthResponse>> withRefreshCookie(AuthResult result) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookieService.build(result.rawRefreshToken()).toString())
                .body(ApiResponse.ok(result.response()));
    }

    private ResponseEntity<ApiResponse<Void>> clearCookie() {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookieService.clear().toString())
                .body(ApiResponse.ok(null));
    }

    private String clientIp(HttpServletRequest request) {
        return clientIpResolver.resolve(request);
    }

    private String userAgent(HttpServletRequest request) {
        return request.getHeader(HttpHeaders.USER_AGENT);
    }
}
