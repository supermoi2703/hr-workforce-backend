package com.hrmworkforce.backend.modules.organization.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.organization.dto.request.PositionRequest;
import com.hrmworkforce.backend.modules.organization.dto.response.PositionResponse;
import com.hrmworkforce.backend.modules.organization.service.PositionAdminService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(name = "Organization: positions")
@RestController
@RequestMapping("/api/positions")
@RequiredArgsConstructor
public class PositionController {

    private final PositionAdminService positionAdminService;

    @Operation(summary = "List positions in use, ordered by code (includeInactive=true adds inactive ones)")
    @PreAuthorize("isAuthenticated()")
    @GetMapping
    public ApiResponse<List<PositionResponse>> list(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return ApiResponse.ok(positionAdminService.list(includeInactive));
    }

    @Operation(summary = "Get a position")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/{id}")
    public ApiResponse<PositionResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(positionAdminService.get(id));
    }

    @Operation(summary = "Create a position (title only, level is on the employee)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ORG_MANAGE + "')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<PositionResponse> create(@Valid @RequestBody PositionRequest request) {
        return ApiResponse.ok(positionAdminService.create(request));
    }

    @Operation(summary = "Replace a position's code and name")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ORG_MANAGE + "')")
    @PutMapping("/{id}")
    public ApiResponse<PositionResponse> update(@PathVariable UUID id, @Valid @RequestBody PositionRequest request) {
        return ApiResponse.ok(positionAdminService.update(id, request));
    }

    @Operation(summary = "Stop using a position (no-op if already inactive)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ORG_MANAGE + "')")
    @PostMapping("/{id}/deactivate")
    public ApiResponse<PositionResponse> deactivate(@PathVariable UUID id) {
        return ApiResponse.ok(positionAdminService.setActive(id, false));
    }

    @Operation(summary = "Use an inactive position again (no-op if already active)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ORG_MANAGE + "')")
    @PostMapping("/{id}/activate")
    public ApiResponse<PositionResponse> activate(@PathVariable UUID id) {
        return ApiResponse.ok(positionAdminService.setActive(id, true));
    }
}
