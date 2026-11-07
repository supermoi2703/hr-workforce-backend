package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SprintCloseRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SprintPersonCapacity;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SprintRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.SprintResponse;
import com.hrmworkforce.backend.modules.project.service.SprintService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(name = "Sprints")
@RestController
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class SprintController {

    private final SprintService service;

    @Operation(summary = "Sprints of a project, newest first")
    @GetMapping("/api/projects/{projectId}/sprints")
    public ApiResponse<List<SprintResponse>> list(@PathVariable UUID projectId) {
        return ApiResponse.ok(service.list(projectId));
    }

    @Operation(summary = "Plan a sprint")
    @PostMapping("/api/projects/{projectId}/sprints")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<SprintResponse> create(@PathVariable UUID projectId, @Valid @RequestBody SprintRequest request) {
        return ApiResponse.ok(service.create(projectId, request));
    }

    @Operation(summary = "Start a sprint: records the committed estimate")
    @PostMapping("/api/sprints/{id}/start")
    public ApiResponse<SprintResponse> start(@PathVariable UUID id) {
        return ApiResponse.ok(service.start(id));
    }

    @Operation(summary = "Close a sprint: open tasks go to the backlog or the given sprint")
    @PostMapping("/api/sprints/{id}/close")
    public ApiResponse<SprintResponse> close(@PathVariable UUID id,
                                             @RequestBody(required = false) SprintCloseRequest request) {
        return ApiResponse.ok(service.close(id, request));
    }

    @Operation(summary = "Capacity against assigned work for each member of the sprint")
    @GetMapping("/api/sprints/{id}/capacity")
    public ApiResponse<List<SprintPersonCapacity>> capacity(@PathVariable UUID id) {
        return ApiResponse.ok(service.capacity(id));
    }
}
