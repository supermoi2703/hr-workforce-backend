package com.hrmworkforce.backend.modules.file.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.file.dto.request.CreateUploadUrlRequest;
import com.hrmworkforce.backend.modules.file.dto.response.DownloadUrlResponse;
import com.hrmworkforce.backend.modules.file.dto.response.StoredFileResponse;
import com.hrmworkforce.backend.modules.file.dto.response.UploadUrlResponse;
import com.hrmworkforce.backend.modules.file.service.FileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/*
 Mọi người dùng đã đăng nhập đều gọi được. FileService kiểm quyền theo mục đích của file.
 */
@Tag(name = "Files")
@RestController
@RequestMapping("/api/files")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class FileController {

    private final FileService fileService;

    @Operation(summary = "Get a presigned URL to upload a file directly to storage (step 1)")
    @PostMapping("/upload-url")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<UploadUrlResponse> createUploadUrl(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                                          @Valid @RequestBody CreateUploadUrlRequest request) {
        return ApiResponse.ok(fileService.createUploadUrl(currentUser, request));
    }

    @Operation(summary = "Confirm the upload finished; the file becomes ACTIVE (step 2)")
    @PostMapping("/{id}/complete")
    public ApiResponse<StoredFileResponse> complete(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                                    @PathVariable UUID id) {
        return ApiResponse.ok(fileService.completeUpload(currentUser, id));
    }

    @Operation(summary = "Get file metadata if the caller can read the file",
            description = "Attendance photos require the employee in the photo or HR within their data scope.")
    @GetMapping("/{id}")
    public ApiResponse<StoredFileResponse> get(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                               @PathVariable UUID id) {
        return ApiResponse.ok(fileService.get(currentUser, id));
    }

    @Operation(summary = "Get a short-lived URL to view or download the file",
            description = "Attendance photos require the employee in the photo or HR within their data scope.")
    @GetMapping("/{id}/download-url")
    public ApiResponse<DownloadUrlResponse> downloadUrl(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                                        @PathVariable UUID id) {
        return ApiResponse.ok(fileService.createDownloadUrl(currentUser, id));
    }
}
