package com.hrmworkforce.backend.modules.approval.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalDetail;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApprovalSummary;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.ApproveRequest;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.RejectRequest;
import com.hrmworkforce.backend.modules.approval.dto.ApprovalDtos.WithdrawRequest;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalStatus;
import com.hrmworkforce.backend.modules.approval.enums.ApprovalType;
import com.hrmworkforce.backend.modules.approval.service.ApprovalQueryService;
import com.hrmworkforce.backend.modules.approval.service.ApprovalService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/**
 * API chung cho mọi loại yêu cầu duyệt. Tạo yêu cầu KHÔNG ở đây: module gốc gọi ApprovalService.submit trong API
 * của nó (vd POST /api/leave-requests).
 */
@Tag(name = "Approvals")
@RestController
@RequestMapping("/api/approvals")
@RequiredArgsConstructor
public class ApprovalController {

    private final ApprovalService approvalService;
    private final ApprovalQueryService approvalQueryService;

    @Operation(summary = "Requests waiting for my decision at their current step")
    @GetMapping("/inbox")
    public ApiResponse<PageResponse<ApprovalSummary>> inbox(
            @RequestParam(required = false) ApprovalType type,
            @ParameterObject @PageableDefault(size = 20, sort = "submittedAt", direction = Sort.Direction.DESC)
            Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(approvalQueryService.inbox(type, pageable)));
    }

    @Operation(summary = "Requests I submitted")
    @GetMapping("/mine")
    public ApiResponse<PageResponse<ApprovalSummary>> mine(
            @RequestParam(required = false) ApprovalStatus status,
            @RequestParam(required = false) ApprovalType type,
            @ParameterObject @PageableDefault(size = 20, sort = "submittedAt", direction = Sort.Direction.DESC)
            Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(approvalQueryService.mine(status, type, pageable)));
    }

    @Operation(summary = "All approval requests")
    @PreAuthorize("hasAuthority('" + PermissionCodes.APPROVAL_READ_ALL + "')")
    @GetMapping
    public ApiResponse<PageResponse<ApprovalSummary>> all(
            @RequestParam(required = false) ApprovalType type,
            @RequestParam(required = false) ApprovalStatus status,
            @RequestParam(required = false) UUID officeId,
            @ParameterObject @PageableDefault(size = 20, sort = "submittedAt", direction = Sort.Direction.DESC)
            Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(approvalQueryService.all(type, status, officeId, pageable)));
    }

    @Operation(summary = "Request detail: steps, approvers, decisions and timeline")
    @GetMapping("/{id}")
    public ApiResponse<ApprovalDetail> detail(@PathVariable UUID id) {
        return ApiResponse.ok(approvalQueryService.detail(id));
    }

    @Operation(summary = "Approve my part of the current step")
    @PostMapping("/{id}/approve")
    public ApiResponse<ApprovalSummary> approve(@PathVariable UUID id,
                                                @Valid @RequestBody(required = false) ApproveRequest request) {
        return ApiResponse.ok(approvalService.approve(id, request == null ? null : request.comment()));
    }

    @Operation(summary = "Reject the request (a reason is required)")
    @PostMapping("/{id}/reject")
    public ApiResponse<ApprovalSummary> reject(@PathVariable UUID id, @Valid @RequestBody RejectRequest request) {
        return ApiResponse.ok(approvalService.reject(id, request.comment().trim()));
    }

    @Operation(summary = "Withdraw my pending request")
    @PostMapping("/{id}/withdraw")
    public ApiResponse<ApprovalSummary> withdraw(@PathVariable UUID id,
                                                 @Valid @RequestBody(required = false) WithdrawRequest request) {
        return ApiResponse.ok(approvalService.withdraw(id, request == null ? null : request.reason()));
    }
}
