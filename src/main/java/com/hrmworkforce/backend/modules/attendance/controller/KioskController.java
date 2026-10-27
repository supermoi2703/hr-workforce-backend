package com.hrmworkforce.backend.modules.attendance.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.common.web.ClientIpResolver;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.ConfirmationRequest;
import com.hrmworkforce.backend.modules.attendance.dto.AttendanceDtos.ScanResponse;
import com.hrmworkforce.backend.modules.attendance.service.FacePunchService;
import com.hrmworkforce.backend.modules.face.service.FaceImages;
import io.swagger.v3.oas.annotations.Operation;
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

/*
 Máy chấm công ở văn phòng (trang /kiosk). Bản demo: kiosk chạy bằng tài khoản HR đã đăng nhập (attendance:kiosk);
 token thiết bị (kiosk_devices) làm sau.
 */
@Tag(name = "Attendance kiosk")
@RestController
@RequestMapping("/api/kiosk/scans")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('attendance:kiosk')")
public class KioskController {

    private final FacePunchService facePunchService;
    private final ClientIpResolver clientIpResolver;

    @Operation(summary = "Recognize one face among registered employees and record a punch when the match is high")
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ApiResponse<ScanResponse> scan(@AuthenticationPrincipal AuthenticatedUser currentUser,
                                          @RequestParam("image") MultipartFile image, HttpServletRequest request) {
        return ApiResponse.ok(facePunchService.kioskScan(FaceImages.bytesOf(image), currentUser,
                clientIpResolver.resolve(request)));
    }

    @Operation(summary = "Answer \"Is this you?\" for a medium match; yes records the punch")
    @PostMapping("/{confirmationId}/confirmation")
    public ApiResponse<ScanResponse> confirm(@PathVariable UUID confirmationId,
                                             @RequestBody ConfirmationRequest body) {
        return ApiResponse.ok(facePunchService.kioskConfirm(confirmationId, body.accepted()));
    }
}
