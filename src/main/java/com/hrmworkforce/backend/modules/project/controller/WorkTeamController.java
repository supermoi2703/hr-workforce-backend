package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.WorkTeamDetail;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.WorkTeamRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.WorkTeamResponse;
import com.hrmworkforce.backend.modules.project.service.WorkTeamService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(name = "Work teams")
@RestController
@RequestMapping("/api/work-teams")
@RequiredArgsConstructor
public class WorkTeamController {

    private final WorkTeamService service;

    @Operation(summary = "List work teams")
    @PreAuthorize("isAuthenticated()")
    @GetMapping
    public ApiResponse<List<WorkTeamResponse>> list(@RequestParam(required = false) String q) {
        return ApiResponse.ok(service.list(q));
    }

    @Operation(summary = "Get a work team with its members")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/{id}")
    public ApiResponse<WorkTeamDetail> get(@PathVariable UUID id) {
        return ApiResponse.ok(service.get(id));
    }

    @Operation(summary = "Create a work team")
    @PreAuthorize("hasAuthority('" + PermissionCodes.WORK_TEAM_CREATE + "')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<WorkTeamDetail> create(@Valid @RequestBody WorkTeamRequest request) {
        return ApiResponse.ok(service.create(request));
    }

    @Operation(summary = "Update a work team (creator, lead or work-team:admin)")
    @PreAuthorize("isAuthenticated()")
    @PutMapping("/{id}")
    public ApiResponse<WorkTeamDetail> update(@PathVariable UUID id, @Valid @RequestBody WorkTeamRequest request) {
        return ApiResponse.ok(service.update(id, request));
    }

    @Operation(summary = "Add a member (creator, lead or work-team:admin)")
    @PreAuthorize("isAuthenticated()")
    @PutMapping("/{id}/members/{employeeId}")
    public ApiResponse<WorkTeamDetail> addMember(@PathVariable UUID id, @PathVariable UUID employeeId) {
        return ApiResponse.ok(service.addMember(id, employeeId));
    }

    @Operation(summary = "Remove a member (creator, lead or work-team:admin)")
    @PreAuthorize("isAuthenticated()")
    @DeleteMapping("/{id}/members/{employeeId}")
    public ApiResponse<WorkTeamDetail> removeMember(@PathVariable UUID id, @PathVariable UUID employeeId) {
        return ApiResponse.ok(service.removeMember(id, employeeId));
    }
}
