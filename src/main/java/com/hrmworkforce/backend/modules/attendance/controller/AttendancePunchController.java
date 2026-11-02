package com.hrmworkforce.backend.modules.attendance.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.common.web.ClientIpResolver;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.PunchResponse;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.ScanResponse;
import com.hrmworkforce.backend.modules.attendance.service.AttendancePunchService;
import com.hrmworkforce.backend.modules.attendance.service.FacePunchService;
import com.hrmworkforce.backend.modules.face.service.FaceImages;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.time.LocalDate;
import java.util.UUID;

@Tag(name = "Attendance punches")
@RestController
@RequestMapping("/api/attendance-punches")
@RequiredArgsConstructor
public class AttendancePunchController {

    private final AttendancePunchService punchService;
    private final FacePunchService facePunchService;
    private final ClientIpResolver clientIpResolver;

    @Operation(summary = "List punches in a date range, within the caller's data scope (newest first)")
    @GetMapping
    @PreAuthorize("hasAuthority('attendance:read')")
    public ApiResponse<PageResponse<PunchResponse>> list(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @Parameter(description = "Only this employee") @RequestParam(required = false) UUID employeeId,
            @PageableDefault(size = 50, sort = "punchedAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(punchService.list(from, to, employeeId, pageable)));
    }

    @Operation(summary = "Punch with own face (1:1 against the registered face of the signed-in employee)")
    @PostMapping(value = "/me", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<ScanResponse> punchMe(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                             @RequestParam("image") MultipartFile image, HttpServletRequest request) {
        return ApiResponse.ok(facePunchService.personalPunch(FaceImages.bytesOf(image), currentUser,
                clientIpResolver.resolve(request)));
    }
}
