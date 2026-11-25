package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.AssignRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.AssigneeSuggestions;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.CommentRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.CommentResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.EventResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.LinkRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.MoveSprintRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.MyWorkResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.TaskCard;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.TaskRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.TaskResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.TransitionRequest;
import com.hrmworkforce.backend.modules.project.enums.SuggestionScope;
import com.hrmworkforce.backend.modules.project.enums.TaskStatus;
import com.hrmworkforce.backend.modules.project.service.AssigneeSuggestionService;
import com.hrmworkforce.backend.modules.project.service.AssigneeSuggestionService.SuggestionCriteria;
import com.hrmworkforce.backend.modules.project.service.MyWorkService;
import com.hrmworkforce.backend.modules.project.service.TaskActivityService;
import com.hrmworkforce.backend.modules.project.service.TaskService;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Tag(name = "Tasks")
@RestController
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class TaskController {

    private final TaskService taskService;
    private final TaskActivityService activityService;
    private final AssigneeSuggestionService suggestionService;
    private final MyWorkService myWorkService;

    @Operation(summary = "Tasks of a project, paged")
    @GetMapping("/api/projects/{projectId}/tasks")
    public ApiResponse<PageResponse<TaskCard>> list(
            @PathVariable UUID projectId,
            @RequestParam(required = false) TaskStatus status,
            @RequestParam(required = false) UUID assigneeId,
            @RequestParam(required = false) String q,
            @PageableDefault(size = 50, sort = "number", direction = Sort.Direction.DESC) Pageable pageable) {
        return ApiResponse.ok(taskService.list(projectId, status, assigneeId, q, pageable));
    }

    @Operation(summary = "Cards for the board; the Done column only shows the last 14 days")
    @GetMapping("/api/projects/{projectId}/board")
    public ApiResponse<List<TaskCard>> board(@PathVariable UUID projectId,
                                             @RequestParam(required = false) UUID sprintId,
                                             @RequestParam(required = false) UUID assigneeId) {
        return ApiResponse.ok(taskService.board(projectId, sprintId, assigneeId));
    }

    @Operation(summary = "Create a task")
    @PostMapping("/api/projects/{projectId}/tasks")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<TaskResponse> create(@PathVariable UUID projectId, @Valid @RequestBody TaskRequest request) {
        return ApiResponse.ok(taskService.create(projectId, request));
    }

    @Operation(summary = "Get a task by key, e.g. HRM-12")
    @GetMapping("/api/tasks/by-key/{key}")
    public ApiResponse<TaskResponse> getByKey(@PathVariable String key) {
        return ApiResponse.ok(taskService.getByKey(key));
    }

    @Operation(summary = "Update a task")
    @PutMapping("/api/tasks/{id}")
    public ApiResponse<TaskResponse> update(@PathVariable UUID id, @Valid @RequestBody TaskRequest request) {
        return ApiResponse.ok(taskService.update(id, request));
    }

    @Operation(summary = "Change status")
    @PostMapping("/api/tasks/{id}/transitions")
    public ApiResponse<TaskResponse> transition(@PathVariable UUID id, @Valid @RequestBody TransitionRequest request) {
        return ApiResponse.ok(taskService.transition(id, request));
    }

    @Operation(summary = "Assign or reassign")
    @PostMapping("/api/tasks/{id}/assign")
    public ApiResponse<TaskResponse> assign(@PathVariable UUID id, @Valid @RequestBody AssignRequest request) {
        return ApiResponse.ok(taskService.assign(id, request));
    }

    @Operation(summary = "Move to a sprint, or to the backlog when sprintId is null")
    @PostMapping("/api/tasks/{id}/sprint")
    public ApiResponse<TaskResponse> moveToSprint(@PathVariable UUID id, @Valid @RequestBody MoveSprintRequest request) {
        return ApiResponse.ok(taskService.moveToSprint(id, request));
    }

    @Operation(summary = "Delete a task without logged time")
    @DeleteMapping("/api/tasks/{id}")
    public ApiResponse<Void> delete(@PathVariable UUID id) {
        taskService.delete(id);
        return ApiResponse.ok(null);
    }

    @Operation(summary = "Comments of a task")
    @GetMapping("/api/tasks/{id}/comments")
    public ApiResponse<List<CommentResponse>> comments(@PathVariable UUID id) {
        return ApiResponse.ok(activityService.comments(id));
    }

    @Operation(summary = "Add a comment")
    @PostMapping("/api/tasks/{id}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CommentResponse> addComment(@PathVariable UUID id, @Valid @RequestBody CommentRequest request) {
        return ApiResponse.ok(activityService.addComment(id, request.body()));
    }

    @Operation(summary = "Add a blocking link")
    @PostMapping("/api/tasks/{id}/links")
    public ApiResponse<Void> addLink(@PathVariable UUID id, @Valid @RequestBody LinkRequest request) {
        activityService.addLink(id, request);
        return ApiResponse.ok(null);
    }

    @Operation(summary = "Remove a blocking link")
    @DeleteMapping("/api/tasks/{id}/links/{linkId}")
    public ApiResponse<Void> removeLink(@PathVariable UUID id, @PathVariable UUID linkId) {
        activityService.removeLink(id, linkId);
        return ApiResponse.ok(null);
    }

    @Operation(summary = "History of a task")
    @GetMapping("/api/tasks/{id}/events")
    public ApiResponse<List<EventResponse>> events(@PathVariable UUID id) {
        return ApiResponse.ok(activityService.events(id));
    }

    @Operation(summary = "Rule based suggestions for who could take this task: project members and, when the task "
            + "lists skills, people outside the project who have them. Ranked by load zone if they take it, with "
            + "reason codes. Red people are left out and counted. Never assigns anyone. Optional skills "
            + "(<skillId>:<level>, comma separated, at most 10) are added to the task's own skills, and from/to "
            + "replace the period taken from the task dates (not before today, at most 90 days); the AI assistant "
            + "opens this list with the conditions it understood")
    @GetMapping("/api/tasks/{id}/assignee-suggestions")
    public ApiResponse<AssigneeSuggestions> suggestions(
            @PathVariable UUID id,
            @RequestParam(required = false) SuggestionScope scope,
            @RequestParam(required = false) UUID officeId,
            @RequestParam(required = false) Integer outsideLimit,
            @RequestParam(required = false) String skills,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        SuggestionCriteria criteria = SuggestionCriteria.of(scope, officeId, outsideLimit)
                .with(AssigneeSuggestionService.parseSkills(skills), from, to);
        return ApiResponse.ok(suggestionService.suggest(id, criteria));
    }

    @Operation(summary = "Open tasks assigned to me on every project")
    @GetMapping("/api/my-work")
    public ApiResponse<MyWorkResponse> myWork() {
        return ApiResponse.ok(myWorkService.myWork());
    }

    @Operation(summary = "Change the task baseline (estimate, due date) used by KPI. Only the project manager of the "
            + "project today, with a reason; null fields keep the current baseline")
    @PutMapping("/api/tasks/{id}/baseline")
    public ApiResponse<TaskResponse> changeBaseline(
            @PathVariable UUID id,
            // Tên đầy đủ để không chạm khối import (giảm xung đột khi gộp nhánh)
            @Valid @RequestBody com.hrmworkforce.backend.modules.project.dto.ProjectDtos.BaselineRequest request) {
        return ApiResponse.ok(taskService.changeBaseline(id, request));
    }
}
