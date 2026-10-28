package com.hrmworkforce.backend.modules.organization.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.organization.dto.request.OfficeRequest;
import com.hrmworkforce.backend.modules.organization.dto.response.OfficeResponse;
import com.hrmworkforce.backend.modules.organization.service.OfficeAdminService;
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

@Tag(name = "Organization: offices")
@RestController
@RequestMapping("/api/offices")
@RequiredArgsConstructor
public class OfficeController {

    private final OfficeAdminService officeAdminService;

    @Operation(summary = "List offices in use, ordered by code (includeInactive=true adds inactive ones)")
    @PreAuthorize("isAuthenticated()")
    @GetMapping
    public ApiResponse<List<OfficeResponse>> list(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return ApiResponse.ok(officeAdminService.list(includeInactive));
    }

    @Operation(summary = "Get an office")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/{id}")
    public ApiResponse<OfficeResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(officeAdminService.get(id));
    }

    @Operation(summary = "Create an office (timezone defaults to Asia/Ho_Chi_Minh)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ORG_MANAGE + "')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<OfficeResponse> create(@Valid @RequestBody OfficeRequest request) {
        return ApiResponse.ok(officeAdminService.create(request));
    }

    @Operation(summary = "Replace an office's fields")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ORG_MANAGE + "')")
    @PutMapping("/{id}")
    public ApiResponse<OfficeResponse> update(@PathVariable UUID id, @Valid @RequestBody OfficeRequest request) {
        return ApiResponse.ok(officeAdminService.update(id, request));
    }

    @Operation(summary = "Stop using an office (no-op if already inactive)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ORG_MANAGE + "')")
    @PostMapping("/{id}/deactivate")
    public ApiResponse<OfficeResponse> deactivate(@PathVariable UUID id) {
        return ApiResponse.ok(officeAdminService.setActive(id, false));
    }

    @Operation(summary = "Use an inactive office again (no-op if already active)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ORG_MANAGE + "')")
    @PostMapping("/{id}/activate")
    public ApiResponse<OfficeResponse> activate(@PathVariable UUID id) {
        return ApiResponse.ok(officeAdminService.setActive(id, true));
    }
}
