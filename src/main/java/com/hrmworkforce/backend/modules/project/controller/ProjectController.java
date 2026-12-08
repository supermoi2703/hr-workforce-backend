package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.project.dto.request.ChangeProjectManagerRequest;
import com.hrmworkforce.backend.modules.project.dto.request.CreateProjectRequest;
import com.hrmworkforce.backend.modules.project.dto.request.ObserverRequest;
import com.hrmworkforce.backend.modules.project.dto.request.ProjectSettingsRequest;
import com.hrmworkforce.backend.modules.project.dto.request.UpdateProjectRequest;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectCreateScopeResponse;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectListItemResponse;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectMemberResponse;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectPersonOptionResponse;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectResponse;
import com.hrmworkforce.backend.modules.project.enums.ProjectStage;
import com.hrmworkforce.backend.modules.project.enums.ProjectStatus;
import com.hrmworkforce.backend.modules.project.enums.ProjectType;
import com.hrmworkforce.backend.modules.project.service.ProjectAccessService;
import com.hrmworkforce.backend.modules.project.service.ProjectMemberService;
import com.hrmworkforce.backend.modules.project.service.ProjectPeopleSearchService;
import com.hrmworkforce.backend.modules.project.service.ProjectReadService;
import com.hrmworkforce.backend.modules.project.service.ProjectService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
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

/**
 * API dự án. Controller chỉ kiểm tra {@code project:read}; quyền trên từng dự án kiểm tra ở service vì phụ thuộc vai trò
 * trong dự án và sơ đồ tổ chức, không phụ thuộc role.
 */
@Tag(name = "Projects")
@RestController
@RequestMapping("/api/projects")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('" + PermissionCodes.PROJECT_READ + "')")
public class ProjectController {

    private final ProjectReadService readService;
    private final ProjectService projectService;
    private final ProjectMemberService memberService;
    private final ProjectAccessService accessService;
    private final ProjectPeopleSearchService peopleSearchService;

    @Operation(summary = "List projects. Every employee sees general project information; mine=true keeps own projects; "
            + "stage filters by date-based state (NOT_STARTED, RUNNING, ENDING_SOON, OVERDUE, CLOSED)")
    @GetMapping
    public ApiResponse<PageResponse<ProjectListItemResponse>> list(
            @RequestParam(required = false) String q,
            @RequestParam(required = false) ProjectStatus status,
            @RequestParam(required = false) ProjectStage stage,
            @RequestParam(required = false) ProjectType type,
            @RequestParam(required = false) UUID departmentId,
            @RequestParam(required = false) UUID officeId,
            @RequestParam(defaultValue = "false") boolean mine,
            @ParameterObject @PageableDefault(size = 20, sort = "code", direction = Sort.Direction.ASC)
            Pageable pageable) {
        return ApiResponse.ok(readService.list(q, status, stage, type, departmentId, officeId, mine, pageable));
    }

    @Operation(summary = "Find working employees across the company for project pickers (PM, observer, allocation). "
            + "Only for project:manage, the director, department heads and current PMs; keyword of at least 2 "
            + "characters, at most 10 results")
    @GetMapping("/people")
    public ApiResponse<List<ProjectPersonOptionResponse>> people(@RequestParam String keyword) {
        return ApiResponse.ok(peopleSearchService.search(keyword));
    }

    @Operation(summary = "Departments the current user can create projects for")
    @GetMapping("/create-scope")
    public ApiResponse<ProjectCreateScopeResponse> createScope() {
        return ApiResponse.ok(accessService.createScope());
    }

    @Operation(summary = "Get a project with the current user's role and allowed actions")
    @GetMapping("/{id}")
    public ApiResponse<ProjectResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(readService.get(id));
    }

    @Operation(summary = "Get a project by its code")
    @GetMapping("/by-code/{code}")
    public ApiResponse<ProjectResponse> getByCode(@PathVariable String code) {
        return ApiResponse.ok(readService.getByCode(code));
    }

    @Operation(summary = "Create a project and appoint its PM (head of that department, director, or project:manage)")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ProjectResponse> create(@Valid @RequestBody CreateProjectRequest request) {
        return ApiResponse.ok(projectService.create(request));
    }

    @Operation(summary = "Update name, description and dates (PM, owner department head, director). No approval needed")
    @PutMapping("/{id}")
    public ApiResponse<ProjectResponse> update(@PathVariable UUID id, @Valid @RequestBody UpdateProjectRequest request) {
        return ApiResponse.ok(projectService.update(id, request));
    }

    @Operation(summary = "Update type, billable, owner department and office (owner department head, director)")
    @PutMapping("/{id}/settings")
    public ApiResponse<ProjectResponse> updateSettings(@PathVariable UUID id,
                                                       @Valid @RequestBody ProjectSettingsRequest request) {
        return ApiResponse.ok(projectService.updateSettings(id, request));
    }

    @Operation(summary = "Change the PM (owner department head, director). A percent in the body is ignored")
    @PutMapping("/{id}/pm")
    public ApiResponse<ProjectResponse> changeManager(@PathVariable UUID id,
                                                      @Valid @RequestBody ChangeProjectManagerRequest request) {
        return ApiResponse.ok(projectService.changeManager(id, request));
    }

    @Operation(summary = "Close a project: read-only from now on, everyone leaves today")
    @PostMapping("/{id}/close")
    public ApiResponse<ProjectResponse> close(@PathVariable UUID id) {
        return ApiResponse.ok(projectService.close(id));
    }

    @Operation(summary = "List participants; without date: people who have not left. Load in this project over the next 4 weeks (from task hours) shown only when allowed")
    @GetMapping("/{id}/members")
    public ApiResponse<List<ProjectMemberResponse>> members(
            @PathVariable UUID id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ApiResponse.ok(memberService.list(id, date));
    }

    @Operation(summary = "Add an observer (PM, owner department head, director)")
    @PostMapping("/{id}/observers")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<List<ProjectMemberResponse>> addObserver(@PathVariable UUID id,
                                                                @Valid @RequestBody ObserverRequest request) {
        return ApiResponse.ok(memberService.addObserver(id, request.employeeId()));
    }

    @Operation(summary = "Remove an observer (PM, owner department head, director)")
    @DeleteMapping("/{id}/observers/{employeeId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeObserver(@PathVariable UUID id, @PathVariable UUID employeeId) {
        memberService.removeObserver(id, employeeId);
    }
}
