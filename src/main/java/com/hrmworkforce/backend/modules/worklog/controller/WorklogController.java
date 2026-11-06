package com.hrmworkforce.backend.modules.worklog.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.worklog.dto.WorklogDtos.WorklogRequest;
import com.hrmworkforce.backend.modules.worklog.dto.WorklogDtos.WorklogResponse;
import com.hrmworkforce.backend.modules.worklog.service.WorklogService;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(name = "Worklogs")
@RestController
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class WorklogController {

    private final WorklogService service;

    @Operation(summary = "Time logged on a task")
    @GetMapping("/api/tasks/{taskId}/worklogs")
    public ApiResponse<List<WorklogResponse>> list(@PathVariable UUID taskId) {
        return ApiResponse.ok(service.list(taskId));
    }

    @Operation(summary = "Log time on a task")
    @PostMapping("/api/tasks/{taskId}/worklogs")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<WorklogResponse> create(@PathVariable UUID taskId, @Valid @RequestBody WorklogRequest request) {
        return ApiResponse.ok(service.create(taskId, request));
    }

    @Operation(summary = "Delete my own time entry")
    @DeleteMapping("/api/worklogs/{id}")
    public ApiResponse<Void> delete(@PathVariable UUID id) {
        service.delete(id);
        return ApiResponse.ok(null);
    }
}
