package com.hrmworkforce.backend.modules.attendance.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.web.ClientIpResolver;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.ConfirmationRequest;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.ScanResponse;
import com.hrmworkforce.backend.modules.attendance.dto.KioskDtos.PairRequest;
import com.hrmworkforce.backend.modules.attendance.dto.KioskDtos.PairResponse;
import com.hrmworkforce.backend.modules.attendance.security.KioskDeviceAuthenticationFilter;
import com.hrmworkforce.backend.modules.attendance.security.KioskDevicePrincipal;
import com.hrmworkforce.backend.modules.attendance.service.FacePunchService;
import com.hrmworkforce.backend.modules.attendance.service.KioskDeviceService;
import com.hrmworkforce.backend.modules.face.service.FaceImages;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

@Tag(name = "Attendance kiosk")
@RestController
@RequestMapping("/api/kiosk")
@RequiredArgsConstructor
public class KioskController {

    private final FacePunchService facePunchService;
    private final ClientIpResolver clientIpResolver;
    private final KioskDeviceService devices;

    @Operation(summary = "Exchange a one-time pairing code for a kiosk token")
    @SecurityRequirements
    @PostMapping("/pair")
    public ApiResponse<PairResponse> pair(@RequestBody PairRequest body, HttpServletRequest request) {
        return ApiResponse.ok(devices.pair(body.code(), clientIpResolver.resolve(request)));
    }

    @Operation(summary = "Recognize one face among the office's registered employees and record a high match",
            security = @SecurityRequirement(name = KioskDeviceAuthenticationFilter.TOKEN_SCHEME))
    @PostMapping(value = "/scans", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAuthority('" + PermissionCodes.ATTENDANCE_KIOSK + "')")
    public ApiResponse<ScanResponse> scan(@AuthenticationPrincipal KioskDevicePrincipal device,
                                          @RequestParam("image") MultipartFile image, HttpServletRequest request) {
        return ApiResponse.ok(facePunchService.kioskScan(FaceImages.bytesOf(image), device,
                clientIpResolver.resolve(request)));
    }

    @Operation(summary = "Answer \"Is this you?\" for a medium match; yes records the punch",
            security = @SecurityRequirement(name = KioskDeviceAuthenticationFilter.TOKEN_SCHEME))
    @PostMapping("/scans/{confirmationId}/confirmation")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ATTENDANCE_KIOSK + "')")
    public ApiResponse<ScanResponse> confirm(@AuthenticationPrincipal KioskDevicePrincipal device,
                                            @PathVariable UUID confirmationId, @RequestBody ConfirmationRequest body,
                                            HttpServletRequest request) {
        return ApiResponse.ok(facePunchService.kioskConfirm(device, confirmationId, body.accepted(),
                clientIpResolver.resolve(request)));
    }
}
