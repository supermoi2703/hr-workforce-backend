package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.AssignPreview;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.AssignPreviewRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.CapacityResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Candidate;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.ProjectMetrics;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.ProjectOverview;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.RiskItem;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SprintModeRequest;
import com.hrmworkforce.backend.modules.project.dto.TimelineDtos.ProjectTimeline;
import com.hrmworkforce.backend.modules.project.service.CapacityService;
import com.hrmworkforce.backend.modules.project.service.ProjectInsightService;
import com.hrmworkforce.backend.modules.project.service.ProjectStaffingService;
import com.hrmworkforce.backend.modules.project.service.ProjectTimelineService;
import com.hrmworkforce.backend.modules.project.service.SprintService;
import com.hrmworkforce.backend.modules.project.service.TaskAssignPreviewService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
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

// API điều phối gắn với một dự án: chọn người, tổng quan, rủi ro, năng lực, metric, bật sprint. Phân bổ: AllocationController.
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
    private final TaskAssignPreviewService assignPreviewService;
    private final ProjectTimelineService timelineService;

    @Operation(summary = "People from an organization team or another project, to propose for this project. "
            + "With from (and to), each person comes with their load in that period, computed from task hours "
            + "(zone, peak week)")
    @GetMapping("/member-candidates")
    public ApiResponse<List<Candidate>> candidates(
            @PathVariable UUID id,
            @RequestParam(required = false) UUID sourceTeamId,
            @RequestParam(required = false) UUID sourceProjectId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(staffingService.candidates(id, sourceTeamId, sourceProjectId, from, to));
    }

    @Operation(summary = "Preview a person's load if they take a task (form values). Never blocks: yellow means "
            + "the PM should agree with the person, red asks the PM to confirm in the UI")
    @PostMapping("/tasks/assign-preview")
    public ApiResponse<AssignPreview> assignPreview(@PathVariable UUID id,
                                                    @Valid @RequestBody AssignPreviewRequest request) {
        return ApiResponse.ok(assignPreviewService.preview(id, request));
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

    @Operation(summary = "Read-only Gantt: leaf tasks by effective dates (empty dates follow the sprint), sprints and "
            + "people with their load zone. Default 10 weeks from last Monday, at most 26 weeks and 500 tasks")
    @GetMapping("/timeline")
    public ApiResponse<ProjectTimeline> timeline(
            @PathVariable UUID id,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(timelineService.timeline(id, from, to));
    }

    @Operation(summary = "Delivery metrics computed from task history")
    @GetMapping("/metrics")
    public ApiResponse<ProjectMetrics> metrics(@PathVariable UUID id) {
        return ApiResponse.ok(insightService.metrics(id));
    }
}
