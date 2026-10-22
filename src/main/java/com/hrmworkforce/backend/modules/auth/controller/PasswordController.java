package com.hrmworkforce.backend.modules.auth.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.common.web.ClientIpResolver;
import com.hrmworkforce.backend.modules.auth.dto.request.ChangePasswordRequest;
import com.hrmworkforce.backend.modules.auth.dto.request.ForgotPasswordRequest;
import com.hrmworkforce.backend.modules.auth.dto.request.ResetPasswordRequest;
import com.hrmworkforce.backend.modules.auth.security.RefreshTokenCookieService;
import com.hrmworkforce.backend.modules.auth.service.PasswordService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Password")
@RestController
@RequestMapping("/api/auth/password")
@RequiredArgsConstructor
public class PasswordController {

    private static final String FORGOT_MESSAGE = "If an active account exists, a reset code has been sent to its email";

    private final PasswordService passwordService;
    private final ClientIpResolver clientIpResolver;

    @Operation(summary = "Request a password reset code (always returns success to avoid revealing accounts)")
    @PostMapping("/forgot")
    public ApiResponse<Void> forgot(@Valid @RequestBody ForgotPasswordRequest request, HttpServletRequest httpRequest) {
        passwordService.forgotPassword(request.email(), clientIpResolver.resolve(httpRequest));
        return ApiResponse.ok(null, FORGOT_MESSAGE);
    }

    @Operation(summary = "Reset the password with the emailed code; signs out every session")
    @PostMapping("/reset")
    public ApiResponse<Void> reset(@Valid @RequestBody ResetPasswordRequest request, HttpServletRequest httpRequest) {
        passwordService.resetPassword(request.email(), request.otp(), request.newPassword(),
                clientIpResolver.resolve(httpRequest));
        return ApiResponse.ok(null, "Password has been reset, please sign in");
    }

    /**
     * Cookie refresh_token (Path=/api/auth) được gửi kèm → biết phiên hiện tại để giữ lại.
     */
    @Operation(summary = "Change my password; keeps the current session and signs out the others")
    @PostMapping("/change")
    public ApiResponse<Void> change(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @Valid @RequestBody ChangePasswordRequest request,
            @CookieValue(name = RefreshTokenCookieService.COOKIE_NAME, required = false) String refreshToken,
            HttpServletRequest httpRequest) {
        passwordService.changePassword(currentUser, request.currentPassword(), request.newPassword(),
                refreshToken, clientIpResolver.resolve(httpRequest));
        return ApiResponse.ok(null, "Password changed");
    }
}
