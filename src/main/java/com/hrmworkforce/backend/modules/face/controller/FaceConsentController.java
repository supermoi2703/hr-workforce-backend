package com.hrmworkforce.backend.modules.face.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.face.dto.FaceConsentDtos.AcceptRequest;
import com.hrmworkforce.backend.modules.face.dto.FaceConsentDtos.SelfConsentResponse;
import com.hrmworkforce.backend.modules.face.service.FaceConsentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Face data consent")
@RestController
@RequestMapping("/api/face-consents/me")
@PreAuthorize("isAuthenticated()")
@RequiredArgsConstructor
public class FaceConsentController {

    private final FaceConsentService consents;

    @Operation(summary = "Read the current bilingual notice and your face consent status")
    @GetMapping
    public ApiResponse<SelfConsentResponse> getMine() {
        return ApiResponse.ok(consents.getMine());
    }

    @Operation(summary = "Accept the current face consent notice for your employee profile")
    @PostMapping
    public ApiResponse<SelfConsentResponse> acceptMine(@Valid @RequestBody AcceptRequest request) {
        return ApiResponse.ok(consents.acceptMine(request.version()));
    }

    @Operation(summary = "Ask HR to withdraw your face consent, with repeat requests returning the same state")
    @PostMapping("/withdrawal-request")
    public ApiResponse<SelfConsentResponse> requestWithdrawal() {
        return ApiResponse.ok(consents.requestMyWithdrawal());
    }
}
