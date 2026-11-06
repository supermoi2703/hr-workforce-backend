package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.AttachTeamRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.CapacityResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.MemberRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.MemberUpdateRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.MembersResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.ProjectCreateRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.ProjectListItem;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.ProjectMetrics;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.ProjectOverview;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.ProjectResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.ProjectUpdateRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.RiskItem;
import com.hrmworkforce.backend.modules.project.enums.ProjectStatus;
import com.hrmworkforce.backend.modules.project.service.CapacityService;
import com.hrmworkforce.backend.modules.project.service.ProjectDirectoryService;
import com.hrmworkforce.backend.modules.project.service.ProjectInsightService;
import com.hrmworkforce.backend.modules.project.service.ProjectMemberService;
import com.hrmworkforce.backend.modules.project.service.ProjectService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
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

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Tag(name = "Projects")
@RestController
@RequestMapping("/api/projects")
@RequiredArgsConstructor
public class ProjectController {

    private final ProjectService projectService;
    private final ProjectMemberService memberService;
    private final ProjectInsightService insightService;
    private final CapacityService capacityService;
    private final ProjectDirectoryService directoryService;

    @Operation(summary = "List projects the current user may see")
    @PreAuthorize("isAuthenticated()")
    @GetMapping
    public ApiResponse<PageResponse<ProjectListItem>> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) ProjectStatus status,
            @RequestParam(defaultValue = "false") boolean mine,
            @PageableDefault(size = 20, sort = "code", direction = Sort.Direction.ASC) Pageable pageable) {
        return ApiResponse.ok(projectService.list(q, status, mine, pageable));
    }

    @Operation(summary = "Search people to add: code and name only")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/people")
    public ApiResponse<List<Person>> people(@RequestParam(required = false) String q) {
        return ApiResponse.ok(directoryService.search(q));
    }

    @Operation(summary = "Create a project and appoint its manager")
    @PreAuthorize("hasAuthority('" + PermissionCodes.PROJECT_CREATE + "')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ProjectResponse> create(@Valid @RequestBody ProjectCreateRequest request) {
        return ApiResponse.ok(projectService.create(request));
    }

    @Operation(summary = "Get a project by code, with the caller's role and allowed actions")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/by-code/{code}")
    public ApiResponse<ProjectResponse> getByCode(@PathVariable String code) {
        return ApiResponse.ok(projectService.getByCode(code));
    }

    @Operation(summary = "Update a project")
    @PreAuthorize("isAuthenticated()")
    @PutMapping("/{id}")
    public ApiResponse<ProjectResponse> update(@PathVariable UUID id, @Valid @RequestBody ProjectUpdateRequest request) {
        return ApiResponse.ok(projectService.update(id, request));
    }

    @Operation(summary = "Close a project")
    @PreAuthorize("isAuthenticated()")
    @PostMapping("/{id}/close")
    public ApiResponse<ProjectResponse> close(@PathVariable UUID id) {
        return ApiResponse.ok(projectService.setStatus(id, ProjectStatus.CLOSED));
    }

    @Operation(summary = "Reopen a project")
    @PreAuthorize("isAuthenticated()")
    @PostMapping("/{id}/reopen")
    public ApiResponse<ProjectResponse> reopen(@PathVariable UUID id) {
        return ApiResponse.ok(projectService.setStatus(id, ProjectStatus.ACTIVE));
    }

    @Operation(summary = "Attached work teams and active members")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/{id}/members")
    public ApiResponse<MembersResponse> members(@PathVariable UUID id) {
        return ApiResponse.ok(memberService.list(id));
    }

    @Operation(summary = "Add a person, or change the role of an existing member")
    @PreAuthorize("isAuthenticated()")
    @PostMapping("/{id}/members")
    public ApiResponse<MembersResponse> addMember(@PathVariable UUID id, @Valid @RequestBody MemberRequest request) {
        return ApiResponse.ok(memberService.add(id, request));
    }

    @Operation(summary = "Change a member's role and allocation")
    @PreAuthorize("isAuthenticated()")
    @PutMapping("/{id}/members/{employeeId}")
    public ApiResponse<MembersResponse> updateMember(@PathVariable UUID id, @PathVariable UUID employeeId,
                                                     @Valid @RequestBody MemberUpdateRequest request) {
        return ApiResponse.ok(memberService.update(id, employeeId, request));
    }

    @Operation(summary = "Remove a member; their open tasks become unassigned")
    @PreAuthorize("isAuthenticated()")
    @DeleteMapping("/{id}/members/{employeeId}")
    public ApiResponse<MembersResponse> removeMember(@PathVariable UUID id, @PathVariable UUID employeeId) {
        return ApiResponse.ok(memberService.remove(id, employeeId));
    }

    @Operation(summary = "Attach a work team: its members join the project")
    @PreAuthorize("isAuthenticated()")
    @PostMapping("/{id}/teams")
    public ApiResponse<MembersResponse> attachTeam(@PathVariable UUID id, @Valid @RequestBody AttachTeamRequest request) {
        return ApiResponse.ok(memberService.attachTeam(id, request.workTeamId()));
    }

    @Operation(summary = "Sync an attached team: add new people, remove those who left it")
    @PreAuthorize("isAuthenticated()")
    @PostMapping("/{id}/teams/{workTeamId}/sync")
    public ApiResponse<MembersResponse> syncTeam(@PathVariable UUID id, @PathVariable UUID workTeamId) {
        return ApiResponse.ok(memberService.syncTeam(id, workTeamId));
    }

    @Operation(summary = "Detach a work team")
    @PreAuthorize("isAuthenticated()")
    @DeleteMapping("/{id}/teams/{workTeamId}")
    public ApiResponse<MembersResponse> detachTeam(@PathVariable UUID id, @PathVariable UUID workTeamId) {
        return ApiResponse.ok(memberService.detachTeam(id, workTeamId));
    }

    @Operation(summary = "Overview: cards, charts, workload, recent activity")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/{id}/overview")
    public ApiResponse<ProjectOverview> overview(@PathVariable UUID id) {
        return ApiResponse.ok(insightService.overview(id));
    }

    @Operation(summary = "Tasks at risk: leave, not enough time, overdue, blocked")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/{id}/risks")
    public ApiResponse<List<RiskItem>> risks(@PathVariable UUID id) {
        return ApiResponse.ok(insightService.risks(id));
    }

    @Operation(summary = "Weekly capacity and load of project members, from calendar and approved leave")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/{id}/capacity")
    public ApiResponse<CapacityResponse> capacity(
            @PathVariable UUID id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) Integer weeks) {
        return ApiResponse.ok(capacityService.projectCapacity(id, from, weeks));
    }

    @Operation(summary = "Delivery metrics computed from task history")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/{id}/metrics")
    public ApiResponse<ProjectMetrics> metrics(@PathVariable UUID id) {
        return ApiResponse.ok(insightService.metrics(id));
    }
}
