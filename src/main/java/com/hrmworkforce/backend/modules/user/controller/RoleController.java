package com.hrmworkforce.backend.modules.user.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import com.hrmworkforce.backend.modules.user.dto.request.CreateRoleRequest;
import com.hrmworkforce.backend.modules.user.dto.request.UpdateRoleRequest;
import com.hrmworkforce.backend.modules.user.dto.response.PermissionResponse;
import com.hrmworkforce.backend.modules.user.dto.response.RoleResponse;
import com.hrmworkforce.backend.modules.user.service.RoleAdminService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Role administration")
@RestController
@RequiredArgsConstructor
public class RoleController {

    private final RoleAdminService roleAdminService;

    @Operation(summary = "List roles with their permissions and number of users")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ROLE_READ + "')")
    @GetMapping("/api/roles")
    public ApiResponse<List<RoleResponse>> list() {
        return ApiResponse.ok(roleAdminService.listRoles());
    }

    @Operation(summary = "Get a role by code")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ROLE_READ + "')")
    @GetMapping("/api/roles/{code}")
    public ApiResponse<RoleResponse> get(@PathVariable String code) {
        return ApiResponse.ok(roleAdminService.getRole(code));
    }

    @Operation(summary = "Create a custom role")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ROLE_MANAGE + "')")
    @PostMapping("/api/roles")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<RoleResponse> create(@Valid @RequestBody CreateRoleRequest request) {
        return ApiResponse.ok(roleAdminService.create(request));
    }

    @Operation(summary = "Update a role's name, description and permissions (ADMIN role is locked)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ROLE_MANAGE + "')")
    @PutMapping("/api/roles/{code}")
    public ApiResponse<RoleResponse> update(@PathVariable String code, @Valid @RequestBody UpdateRoleRequest request) {
        return ApiResponse.ok(roleAdminService.update(code, request));
    }

    @Operation(summary = "Delete a custom role that is not assigned to any user")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ROLE_MANAGE + "')")
    @DeleteMapping("/api/roles/{code}")
    public ApiResponse<Void> delete(@PathVariable String code) {
        roleAdminService.delete(code);
        return ApiResponse.ok(null);
    }

    @Operation(summary = "List all permissions (for role editing UI)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ROLE_READ + "')")
    @GetMapping("/api/permissions")
    public ApiResponse<List<PermissionResponse>> permissions() {
        return ApiResponse.ok(roleAdminService.listPermissions());
    }
}
