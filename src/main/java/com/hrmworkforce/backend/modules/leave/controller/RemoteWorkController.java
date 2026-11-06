package com.hrmworkforce.backend.modules.leave.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.CancelLeaveRequest;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.ReasonRequest;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.RemoteWorkCreate;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.RemoteWorkDetail;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.RemoteWorkDraft;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.RemoteWorkPreview;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.RemoteWorkResponse;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.RemoteWorkUsage;
import com.hrmworkforce.backend.modules.leave.service.RemoteWorkService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

// Đơn làm từ xa của chính mình. Người duyệt dùng API chung /api/approvals.
@Tag(name = "Remote work")
@RestController
@RequestMapping("/api/remote-work-requests")
@RequiredArgsConstructor
public class RemoteWorkController {

    private final RemoteWorkService remoteWorkService;

    @Operation(summary = "Check a WFH request before sending it: days used, short notice, problem")
    @PostMapping("/preview")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<RemoteWorkPreview> preview(@Valid @RequestBody RemoteWorkDraft draft) {
        return ApiResponse.ok(remoteWorkService.preview(draft));
    }

    @Operation(summary = "Send a WFH request for one day (full day, morning or afternoon); the direct manager approves")
    @PostMapping
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<RemoteWorkResponse> submit(@Valid @RequestBody RemoteWorkCreate request) {
        return ApiResponse.ok(remoteWorkService.submit(request));
    }

    @Operation(summary = "My WFH requests, latest day first")
    @GetMapping("/me")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<List<RemoteWorkResponse>> mine() {
        return ApiResponse.ok(remoteWorkService.mine());
    }

    @Operation(summary = "WFH days held this week and this month, with the limits")
    @GetMapping("/me/usage")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<RemoteWorkUsage> myUsage() {
        return ApiResponse.ok(remoteWorkService.myUsage());
    }

    @Operation(summary = "One WFH request with its approval and cancellation (requester, manager, HR)")
    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<RemoteWorkDetail> detail(@PathVariable UUID id) {
        return ApiResponse.ok(remoteWorkService.detail(id));
    }

    @Operation(summary = "Withdraw my request (or my cancellation) while it waits for approval")
    @PostMapping("/{id}/withdraw")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<RemoteWorkResponse> withdraw(@PathVariable UUID id,
                                                    @Valid @RequestBody(required = false) ReasonRequest body) {
        return ApiResponse.ok(remoteWorkService.withdraw(id, body == null ? null : body.reason()));
    }

    @Operation(summary = "Ask to cancel an approved WFH before that day; the direct manager approves")
    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<RemoteWorkResponse> cancel(@PathVariable UUID id, @Valid @RequestBody CancelLeaveRequest body) {
        return ApiResponse.ok(remoteWorkService.cancel(id, body.reason()));
    }
}
