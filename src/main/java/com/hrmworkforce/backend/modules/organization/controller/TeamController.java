package com.hrmworkforce.backend.modules.organization.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.organization.dto.request.HeadAssignmentRequest;
import com.hrmworkforce.backend.modules.organization.dto.request.TeamRequest;
import com.hrmworkforce.backend.modules.organization.dto.response.HeadHistoryResponse;
import com.hrmworkforce.backend.modules.organization.dto.response.TeamResponse;
import com.hrmworkforce.backend.modules.organization.service.OrgUnitHeadService;
import com.hrmworkforce.backend.modules.organization.service.TeamAdminService;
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

@Tag(name = "Organization: teams")
@RestController
@RequestMapping("/api/teams")
@RequiredArgsConstructor
public class TeamController {

    private final TeamAdminService teamAdminService;
    private final OrgUnitHeadService orgUnitHeadService;

    @Operation(summary = "List teams in use, ordered by code, optionally of one department "
            + "(includeInactive=true adds inactive ones)")
    @PreAuthorize("isAuthenticated()")
    @GetMapping
    public ApiResponse<List<TeamResponse>> list(@RequestParam(required = false) UUID departmentId,
                                                @RequestParam(defaultValue = "false") boolean includeInactive) {
        return ApiResponse.ok(teamAdminService.list(departmentId, includeInactive));
    }

    @Operation(summary = "Get a team")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/{id}")
    public ApiResponse<TeamResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(teamAdminService.get(id));
    }

    @Operation(summary = "Create a team in an active department")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ORG_MANAGE + "')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<TeamResponse> create(@Valid @RequestBody TeamRequest request) {
        return ApiResponse.ok(teamAdminService.create(request));
    }

    @Operation(summary = "Replace a team's code and name (departmentId must stay the same)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ORG_MANAGE + "')")
    @PutMapping("/{id}")
    public ApiResponse<TeamResponse> update(@PathVariable UUID id, @Valid @RequestBody TeamRequest request) {
        return ApiResponse.ok(teamAdminService.update(id, request));
    }

    @Operation(summary = "Stop using a team (no-op if already inactive)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ORG_MANAGE + "')")
    @PostMapping("/{id}/deactivate")
    public ApiResponse<TeamResponse> deactivate(@PathVariable UUID id) {
        return ApiResponse.ok(teamAdminService.setActive(id, false));
    }

    @Operation(summary = "Use an inactive team again; its department must be active")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ORG_MANAGE + "')")
    @PostMapping("/{id}/activate")
    public ApiResponse<TeamResponse> activate(@PathVariable UUID id) {
        return ApiResponse.ok(teamAdminService.setActive(id, true));
    }

    @Operation(summary = "Assign the team lead (an ACTIVE member of the team); employeeId null clears it")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ORG_MANAGE + "')")
    @PutMapping("/{id}/lead")
    public ApiResponse<TeamResponse> assignLead(@PathVariable UUID id, @RequestBody HeadAssignmentRequest request) {
        return ApiResponse.ok(orgUnitHeadService.assignTeamLead(id, request.employeeId()));
    }

    @Operation(summary = "Who led the team and when, newest first")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/{id}/lead-history")
    public ApiResponse<List<HeadHistoryResponse>> leadHistory(@PathVariable UUID id) {
        return ApiResponse.ok(orgUnitHeadService.teamLeadHistory(id));
    }
}
