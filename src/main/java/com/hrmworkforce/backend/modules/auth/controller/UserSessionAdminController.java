package com.hrmworkforce.backend.modules.auth.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.auth.dto.response.SessionResponse;
import com.hrmworkforce.backend.modules.auth.enums.SessionRevokeReason;
import com.hrmworkforce.backend.modules.auth.service.SessionService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import com.hrmworkforce.backend.modules.user.service.UserAdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Admin xem / thu hồi phiên đăng nhập của user khác. Đường dẫn thuộc /api/users nhưng dữ liệu là phiên
 * nên nằm ở module auth.
 */
@Slf4j
@Tag(name = "User administration")
@RestController
@RequestMapping("/api/users/{userId}")
@RequiredArgsConstructor
public class UserSessionAdminController {

    private final SessionService sessionService;
    private final UserAdminService userAdminService;

    @Operation(summary = "List active sessions of a user")
    @PreAuthorize("hasAuthority('" + PermissionCodes.SESSION_READ_ALL + "')")
    @GetMapping("/sessions")
    public ApiResponse<List<SessionResponse>> sessions(@PathVariable UUID userId) {
        userAdminService.getDetail(userId); // 404 nếu user không tồn tại
        return ApiResponse.ok(SessionController.toResponses(sessionService.listActive(userId), null));
    }

    @Operation(summary = "Force a user to sign out from all devices")
    @PreAuthorize("hasAuthority('" + PermissionCodes.USER_LOCK + "')")
    @PostMapping("/logout-all")
    public ApiResponse<Void> forceLogoutAll(@AuthenticationPrincipal AuthenticatedUser actor,
                                            @PathVariable UUID userId) {
        userAdminService.ensureCanManage(actor, userId);
        int revoked = sessionService.revokeAllForUser(userId, SessionRevokeReason.FORCED_BY_ADMIN);
        log.info("User {} forced user {} to sign out ({} sessions revoked)", actor.userId(), userId, revoked);
        return ApiResponse.ok(null);
    }
}
