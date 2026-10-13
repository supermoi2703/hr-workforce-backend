package com.hrmworkforce.backend.modules.user.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.dto.request.AssignRolesRequest;
import com.hrmworkforce.backend.modules.user.dto.request.CreateUserRequest;
import com.hrmworkforce.backend.modules.user.dto.request.UpdateUserRequest;
import com.hrmworkforce.backend.modules.user.dto.response.UserDetailResponse;
import com.hrmworkforce.backend.modules.user.dto.response.UserResponse;
import com.hrmworkforce.backend.modules.user.enums.UserStatus;
import com.hrmworkforce.backend.modules.user.service.UserAdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@Tag(name = "User administration")
@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
public class UserAdminController {

    private final UserAdminService userAdminService;

    @Operation(summary = "Search users by keyword (email or name), status and role")
    @PreAuthorize("hasAuthority('" + PermissionCodes.USER_READ + "')")
    @GetMapping
    public ApiResponse<PageResponse<UserResponse>> search(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) UserStatus status,
            @RequestParam(required = false) String role,
            @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(userAdminService.search(keyword, status, role, pageable)));
    }

    @Operation(summary = "Create a PENDING account; an activation code is emailed to the user")
    @PreAuthorize("hasAuthority('" + PermissionCodes.USER_CREATE + "')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<UserDetailResponse> create(@AuthenticationPrincipal AuthenticatedUser actor,
                                                  @Valid @RequestBody CreateUserRequest request) {
        return ApiResponse.ok(userAdminService.createUser(actor, request));
    }

    @Operation(summary = "Get user detail")
    @PreAuthorize("hasAuthority('" + PermissionCodes.USER_READ + "')")
    @GetMapping("/{id}")
    public ApiResponse<UserDetailResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(userAdminService.getDetail(id));
    }

    @Operation(summary = "Update user profile (display name)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.USER_UPDATE + "')")
    @PatchMapping("/{id}")
    public ApiResponse<UserDetailResponse> update(@AuthenticationPrincipal AuthenticatedUser actor,
                                                  @PathVariable UUID id,
                                                  @Valid @RequestBody UpdateUserRequest request) {
        return ApiResponse.ok(userAdminService.updateProfile(actor, id, request));
    }

    @Operation(summary = "Lock an ACTIVE account and revoke all its sessions")
    @PreAuthorize("hasAuthority('" + PermissionCodes.USER_LOCK + "')")
    @PostMapping("/{id}/lock")
    public ApiResponse<UserDetailResponse> lock(@AuthenticationPrincipal AuthenticatedUser actor,
                                                @PathVariable UUID id) {
        return ApiResponse.ok(userAdminService.lock(actor, id));
    }

    @Operation(summary = "Unlock a LOCKED account")
    @PreAuthorize("hasAuthority('" + PermissionCodes.USER_LOCK + "')")
    @PostMapping("/{id}/unlock")
    public ApiResponse<UserDetailResponse> unlock(@AuthenticationPrincipal AuthenticatedUser actor,
                                                  @PathVariable UUID id) {
        return ApiResponse.ok(userAdminService.unlock(actor, id));
    }

    @Operation(summary = "Disable an account (e.g. employee left) and revoke all its sessions")
    @PreAuthorize("hasAuthority('" + PermissionCodes.USER_LOCK + "')")
    @PostMapping("/{id}/disable")
    public ApiResponse<UserDetailResponse> disable(@AuthenticationPrincipal AuthenticatedUser actor,
                                                   @PathVariable UUID id) {
        return ApiResponse.ok(userAdminService.disable(actor, id));
    }

    @Operation(summary = "Re-enable a DISABLED account (ADMIN only)")
    @PreAuthorize("hasRole('" + RoleCodes.ADMIN + "')")
    @PostMapping("/{id}/enable")
    public ApiResponse<UserDetailResponse> enable(@AuthenticationPrincipal AuthenticatedUser actor,
                                                  @PathVariable UUID id) {
        return ApiResponse.ok(userAdminService.enable(actor, id));
    }

    @Operation(summary = "Replace all roles of a user")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ROLE_ASSIGN + "')")
    @PutMapping("/{id}/roles")
    public ApiResponse<UserDetailResponse> assignRoles(@AuthenticationPrincipal AuthenticatedUser actor,
                                                       @PathVariable UUID id,
                                                       @Valid @RequestBody AssignRolesRequest request) {
        return ApiResponse.ok(userAdminService.assignRoles(actor, id, request));
    }
}
