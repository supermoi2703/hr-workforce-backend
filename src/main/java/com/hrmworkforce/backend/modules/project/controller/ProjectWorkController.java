package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.AllocationRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.CapacityResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Candidate;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.ProjectMetrics;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.ProjectOverview;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.RiskItem;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SprintModeRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.StaffingRequest;
import com.hrmworkforce.backend.modules.project.service.CapacityService;
import com.hrmworkforce.backend.modules.project.service.ProjectInsightService;
import com.hrmworkforce.backend.modules.project.service.ProjectStaffingService;
import com.hrmworkforce.backend.modules.project.service.SprintService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

// API điều phối gắn với một dự án: thành viên (tạm, tới khi có 3.4), tổng quan, rủi ro, năng lực, metric, bật sprint.
@Tag(name = "Project coordination")
@RestController
@RequestMapping("/api/projects/{id}")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('" + PermissionCodes.PROJECT_READ + "')")
public class ProjectWorkController {

    private final ProjectStaffingService staffingService;
    private final ProjectInsightService insightService;
    private final CapacityService capacityService;
    private final SprintService sprintService;

    @Operation(summary = "People from an organization team or another project, to pick for this project")
    @GetMapping("/member-candidates")
    public ApiResponse<List<Candidate>> candidates(@PathVariable UUID id,
                                                   @RequestParam(required = false) UUID sourceTeamId,
                                                   @RequestParam(required = false) UUID sourceProjectId) {
        return ApiResponse.ok(staffingService.candidates(id, sourceTeamId, sourceProjectId));
    }

    @Operation(summary = "Add picked people as members. Temporary until approved allocations (3.4). Returns how many joined")
    @PostMapping("/members")
    public ApiResponse<Integer> addMembers(@PathVariable UUID id, @Valid @RequestBody StaffingRequest request) {
        return ApiResponse.ok(staffingService.add(id, request));
    }

    @Operation(summary = "Change a member's allocation percent")
    @PutMapping("/members/{employeeId}")
    public ApiResponse<Void> updateMember(@PathVariable UUID id, @PathVariable UUID employeeId,
                                          @Valid @RequestBody AllocationRequest request) {
        staffingService.updatePercent(id, employeeId, request.allocationPercent());
        return ApiResponse.ok(null);
    }

    @Operation(summary = "Remove a member; their open tasks become unassigned")
    @DeleteMapping("/members/{employeeId}")
    public ApiResponse<Void> removeMember(@PathVariable UUID id, @PathVariable UUID employeeId) {
        staffingService.remove(id, employeeId);
        return ApiResponse.ok(null);
    }

    @Operation(summary = "Turn sprints on or off. Task data is kept either way")
    @PutMapping("/sprint-mode")
    public ApiResponse<Void> sprintMode(@PathVariable UUID id, @Valid @RequestBody SprintModeRequest request) {
        sprintService.setEnabled(id, request.enabled());
        return ApiResponse.ok(null);
    }

    @Operation(summary = "Overview: cards, charts, workload, recent activity")
    @GetMapping("/overview")
    public ApiResponse<ProjectOverview> overview(@PathVariable UUID id) {
        return ApiResponse.ok(insightService.overview(id));
    }

    @Operation(summary = "Tasks at risk: leave, not enough time, overdue, blocked")
    @GetMapping("/risks")
    public ApiResponse<List<RiskItem>> risks(@PathVariable UUID id) {
        return ApiResponse.ok(insightService.risks(id));
    }

    @Operation(summary = "Weekly capacity and load of project members, from calendar and approved leave")
    @GetMapping("/capacity")
    public ApiResponse<CapacityResponse> capacity(
            @PathVariable UUID id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) Integer weeks) {
        return ApiResponse.ok(capacityService.projectCapacity(id, from, weeks));
    }

    @Operation(summary = "Delivery metrics computed from task history")
    @GetMapping("/metrics")
    public ApiResponse<ProjectMetrics> metrics(@PathVariable UUID id) {
        return ApiResponse.ok(insightService.metrics(id));
    }
}
