package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.project.dto.TaskAttachmentDtos.AttachRequest;
import com.hrmworkforce.backend.modules.project.dto.TaskAttachmentDtos.AttachmentList;
import com.hrmworkforce.backend.modules.project.dto.TaskAttachmentDtos.AttachmentResponse;
import com.hrmworkforce.backend.modules.project.service.TaskAttachmentService;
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

import java.util.UUID;

@Tag(name = "Tasks")
@RestController
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class TaskAttachmentController {

    private final TaskAttachmentService attachmentService;

    @Operation(summary = "Attachments of a task with short-lived links, and whether the caller may add or remove them")
    @GetMapping("/api/tasks/{id}/attachments")
    public ApiResponse<AttachmentList> list(@PathVariable UUID id) {
        return ApiResponse.ok(attachmentService.list(id));
    }

    @Operation(summary = "Attach a file uploaded through /api/files (purpose TASK_ATTACHMENT). Only the person who "
            + "created the task or the project manager; at most 10 files per task")
    @PostMapping("/api/tasks/{id}/attachments")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AttachmentResponse> add(@PathVariable UUID id, @Valid @RequestBody AttachRequest request) {
        return ApiResponse.ok(attachmentService.add(id, request.fileId()));
    }

    @Operation(summary = "Remove an attachment and its file. Only the person who created the task or the project manager")
    @DeleteMapping("/api/tasks/{id}/attachments/{attachmentId}")
    public ApiResponse<Void> remove(@PathVariable UUID id, @PathVariable UUID attachmentId) {
        attachmentService.remove(id, attachmentId);
        return ApiResponse.ok(null);
    }
}
