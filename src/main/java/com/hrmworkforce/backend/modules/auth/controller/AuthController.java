package com.hrmworkforce.backend.modules.auth.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.auth.dto.response.MeResponse;
import com.hrmworkforce.backend.modules.auth.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.user.dto.response.UserResponse;
import com.hrmworkforce.backend.modules.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Auth")
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final UserService userService;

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
                currentUser.permissions()));
    }
}
