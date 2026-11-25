package com.hrmworkforce.backend.modules.face.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.face.dto.FaceProfileDtos.EmployeeFaceStatus;
import com.hrmworkforce.backend.modules.face.dto.FaceProfileDtos.FaceProfileResponse;
import com.hrmworkforce.backend.modules.face.service.FaceEnrollmentService;
import com.hrmworkforce.backend.modules.face.service.FaceImages;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

// HR đăng ký / xem / gỡ khuôn mặt của nhân viên (docs/06 B1 luồng phụ "đăng ký khuôn mặt").
@Tag(name = "Face profiles")
@RestController
@RequestMapping("/api/face-profiles")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('face:manage')")
public class FaceProfileController {

    private final FaceEnrollmentService enrollmentService;

    @Operation(summary = "List scoped employees with face registration and consent status")
    @GetMapping
    public ApiResponse<PageResponse<EmployeeFaceStatus>> list(
            @Parameter(description = "Employee code or name") @RequestParam(required = false) String keyword,
            @Parameter(description = "Only employees awaiting consent withdrawal")
            @RequestParam(defaultValue = "false") boolean withdrawalRequested,
            Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(enrollmentService.list(keyword, withdrawalRequested, pageable)));
    }

    @Operation(summary = "Get the face profile of an employee, with the enrollment photos")
    @GetMapping("/{employeeId}")
    public ApiResponse<FaceProfileResponse> get(@PathVariable UUID employeeId) {
        return ApiResponse.ok(enrollmentService.get(employeeId));
    }

    @Operation(summary = "Register or re-register a face after the employee accepts the current notice")
    @PostMapping(value = "/{employeeId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<FaceProfileResponse> enroll(@PathVariable UUID employeeId,
                                                   @RequestParam("photos") List<MultipartFile> photos) {
        return ApiResponse.ok(enrollmentService.enroll(employeeId, FaceImages.bytesOf(photos)));
    }

    @Operation(summary = "Remove face embeddings and complete any pending face consent withdrawal")
    @DeleteMapping("/{employeeId}")
    public ApiResponse<Void> revoke(@PathVariable UUID employeeId) {
        enrollmentService.revoke(employeeId);
        return ApiResponse.ok(null);
    }
}
