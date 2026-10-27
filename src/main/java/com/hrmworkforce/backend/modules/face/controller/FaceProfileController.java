package com.hrmworkforce.backend.modules.face.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.face.dto.FaceProfileDtos.EmployeeFaceStatus;
import com.hrmworkforce.backend.modules.face.dto.FaceProfileDtos.FaceProfileResponse;
import com.hrmworkforce.backend.modules.face.service.FaceEnrollmentService;
import com.hrmworkforce.backend.modules.face.service.FaceImages;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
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

    // Phiên bản nội dung đồng ý hiển thị cho nhân viên; đổi nội dung thì tăng phiên bản.
    static final String DEFAULT_CONSENT_VERSION = "2026-10";

    private final FaceEnrollmentService enrollmentService;

    @Operation(summary = "List employees with their face registration status")
    @GetMapping
    public ApiResponse<PageResponse<EmployeeFaceStatus>> list(
            @Parameter(description = "Employee code or name") @RequestParam(required = false) String keyword,
            Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(enrollmentService.list(keyword, pageable)));
    }

    @Operation(summary = "Get the face profile of an employee, with the enrollment photos")
    @GetMapping("/{employeeId}")
    public ApiResponse<FaceProfileResponse> get(@PathVariable UUID employeeId) {
        return ApiResponse.ok(enrollmentService.get(employeeId));
    }

    @Operation(summary = "Register (or re-register) the face of an employee with 3-5 photos and recorded consent")
    @PostMapping(value = "/{employeeId}", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<FaceProfileResponse> enroll(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                                   @PathVariable UUID employeeId,
                                                   @RequestParam("photos") List<MultipartFile> photos,
                                                   @RequestParam("consent") boolean consent,
                                                   @RequestParam(value = "consentVersion", required = false)
                                                   String consentVersion) {
        String version = consentVersion == null || consentVersion.isBlank() ? DEFAULT_CONSENT_VERSION : consentVersion;
        return ApiResponse.ok(enrollmentService.enroll(employeeId, FaceImages.bytesOf(photos), consent, version, currentUser));
    }

    @Operation(summary = "Remove the face of an employee (embeddings are deleted)")
    @DeleteMapping("/{employeeId}")
    public ApiResponse<Void> revoke(@PathVariable UUID employeeId) {
        enrollmentService.revoke(employeeId);
        return ApiResponse.ok(null);
    }
}
