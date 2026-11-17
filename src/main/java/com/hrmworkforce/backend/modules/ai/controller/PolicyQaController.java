package com.hrmworkforce.backend.modules.ai.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.ai.policyqa.PolicyQaService;
import com.hrmworkforce.backend.modules.ai.policyqa.dto.PolicyQaDtos.AnswerResponse;
import com.hrmworkforce.backend.modules.ai.policyqa.dto.PolicyQaDtos.AskRequest;
import com.hrmworkforce.backend.modules.ai.policyqa.dto.PolicyQaDtos.StatusResponse;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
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

@Tag(name = "AI policy assistant")
@RestController
@RequestMapping("/api/ai/policy-qa")
@RequiredArgsConstructor
public class PolicyQaController {

    private final PolicyQaService service;

    @Operation(summary = "Ask about company policy; the answer comes only from the policy documents and cites them")
    @PreAuthorize("hasAuthority('" + PermissionCodes.AI_POLICY_QA + "')")
    @PostMapping
    public ApiResponse<AnswerResponse> ask(@Valid @RequestBody AskRequest request) {
        return ApiResponse.ok(service.ask(request));
    }

    @Operation(summary = "Whether the assistant is on and how documents are searched")
    @PreAuthorize("hasAuthority('" + PermissionCodes.AI_POLICY_QA + "')")
    @GetMapping("/status")
    public ApiResponse<StatusResponse> status() {
        return ApiResponse.ok(service.status());
    }
}
