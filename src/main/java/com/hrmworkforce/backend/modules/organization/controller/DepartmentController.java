package com.hrmworkforce.backend.modules.organization.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.organization.dto.request.DepartmentRequest;
import com.hrmworkforce.backend.modules.organization.dto.request.HeadAssignmentRequest;
import com.hrmworkforce.backend.modules.organization.dto.response.DepartmentResponse;
import com.hrmworkforce.backend.modules.organization.dto.response.HeadHistoryResponse;
import com.hrmworkforce.backend.modules.organization.service.DepartmentAdminService;
import com.hrmworkforce.backend.modules.organization.service.OrgUnitHeadService;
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

@Tag(name = "Organization: departments")
@RestController
@RequestMapping("/api/departments")
@RequiredArgsConstructor
public class DepartmentController {

    private final DepartmentAdminService departmentAdminService;
    private final OrgUnitHeadService orgUnitHeadService;

    @Operation(summary = "List departments in use, ordered by code (includeInactive=true adds inactive ones)")
    @PreAuthorize("isAuthenticated()")
    @GetMapping
    public ApiResponse<List<DepartmentResponse>> list(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return ApiResponse.ok(departmentAdminService.list(includeInactive));
    }

    @Operation(summary = "Get a department")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/{id}")
    public ApiResponse<DepartmentResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(departmentAdminService.get(id));
    }

    @Operation(summary = "Create a department")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ORG_MANAGE + "')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<DepartmentResponse> create(@Valid @RequestBody DepartmentRequest request) {
        return ApiResponse.ok(departmentAdminService.create(request));
    }

    @Operation(summary = "Replace a department's code and name")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ORG_MANAGE + "')")
    @PutMapping("/{id}")
    public ApiResponse<DepartmentResponse> update(@PathVariable UUID id,
                                                  @Valid @RequestBody DepartmentRequest request) {
        return ApiResponse.ok(departmentAdminService.update(id, request));
    }

    @Operation(summary = "Stop using a department; its teams must be deactivated first")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ORG_MANAGE + "')")
    @PostMapping("/{id}/deactivate")
    public ApiResponse<DepartmentResponse> deactivate(@PathVariable UUID id) {
        return ApiResponse.ok(departmentAdminService.setActive(id, false));
    }

    @Operation(summary = "Use an inactive department again (no-op if already active)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ORG_MANAGE + "')")
    @PostMapping("/{id}/activate")
    public ApiResponse<DepartmentResponse> activate(@PathVariable UUID id) {
        return ApiResponse.ok(departmentAdminService.setActive(id, true));
    }

    @Operation(summary = "Assign the department head (an ACTIVE member of the department); employeeId null clears it")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ORG_MANAGE + "')")
    @PutMapping("/{id}/head")
    public ApiResponse<DepartmentResponse> assignHead(@PathVariable UUID id,
                                                     @RequestBody HeadAssignmentRequest request) {
        return ApiResponse.ok(orgUnitHeadService.assignDepartmentHead(id, request.employeeId()));
    }

    @Operation(summary = "Who headed the department and when, newest first")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/{id}/head-history")
    public ApiResponse<List<HeadHistoryResponse>> headHistory(@PathVariable UUID id) {
        return ApiResponse.ok(orgUnitHeadService.departmentHeadHistory(id));
    }
}
