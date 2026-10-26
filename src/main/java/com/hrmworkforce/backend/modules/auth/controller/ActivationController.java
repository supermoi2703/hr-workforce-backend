package com.hrmworkforce.backend.modules.auth.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.common.web.ClientIpResolver;
import com.hrmworkforce.backend.modules.auth.dto.request.ActivateAccountRequest;
import com.hrmworkforce.backend.modules.auth.dto.request.ResendActivationRequest;
import com.hrmworkforce.backend.modules.auth.service.ActivationService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@Tag(name = "Account activation")
@RestController
@RequiredArgsConstructor
public class ActivationController {

    private static final String RESEND_MESSAGE =
            "If the account is pending activation, a new code has been sent to its email";

    private final ActivationService activationService;
    private final ClientIpResolver clientIpResolver;

    @Operation(summary = "Activate a pending account with the emailed code and a self-chosen password")
    @PostMapping("/api/auth/activation")
    public ApiResponse<Void> activate(@Valid @RequestBody ActivateAccountRequest request,
                                      HttpServletRequest httpRequest) {
        activationService.activate(request.email(), request.otp(), request.password(),
                clientIpResolver.resolve(httpRequest));
        return ApiResponse.ok(null, "Account activated, please sign in");
    }

    @Operation(summary = "Request a new activation code (always returns success to avoid revealing accounts)")
    @PostMapping("/api/auth/activation/resend")
    public ApiResponse<Void> resend(@Valid @RequestBody ResendActivationRequest request,
                                    HttpServletRequest httpRequest) {
        activationService.resendPublic(request.email(), clientIpResolver.resolve(httpRequest));
        return ApiResponse.ok(null, RESEND_MESSAGE);
    }

    @Operation(summary = "HR/Admin resends the activation code of a pending account")
    @PreAuthorize("hasAuthority('" + PermissionCodes.USER_CREATE + "')")
    @PostMapping("/api/users/{id}/resend-activation")
    public ApiResponse<Void> resendByHr(@AuthenticationPrincipal AuthenticatedUser actor, @PathVariable UUID id) {
        activationService.resendByHr(actor, id);
        return ApiResponse.ok(null, "Activation code sent");
    }
}
