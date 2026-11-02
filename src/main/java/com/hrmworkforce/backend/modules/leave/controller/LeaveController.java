package com.hrmworkforce.backend.modules.leave.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.CancelLeaveRequest;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveBalanceResponse;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveDraft;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeavePreview;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveRequestCreate;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveRequestDetail;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveRequestResponse;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.LeaveTypeResponse;
import com.hrmworkforce.backend.modules.leave.dto.LeaveDtos.ReasonRequest;
import com.hrmworkforce.backend.modules.leave.service.LeaveRequestService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

// Đơn nghỉ và số dư phép của chính mình. Người duyệt dùng API chung /api/approvals (hộp việc, duyệt, từ chối).
@Tag(name = "Leave")
@RestController
@RequiredArgsConstructor
public class LeaveController {

    private final LeaveRequestService leaveRequestService;

    @Operation(summary = "Leave types an employee can request")
    @GetMapping("/api/leave-types")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<List<LeaveTypeResponse>> types() {
        return ApiResponse.ok(leaveRequestService.types());
    }

    @Operation(summary = "My annual leave balance (default: this year), with the ledger entries")
    @GetMapping("/api/leave-balances/me")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<LeaveBalanceResponse> myBalance(@RequestParam(required = false) Integer year) {
        return ApiResponse.ok(leaveRequestService.myBalance(year));
    }

    @Operation(summary = "Check a leave request before sending it: working days, short notice, balance after, problem")
    @PostMapping("/api/leave-requests/preview")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<LeavePreview> preview(@Valid @RequestBody LeaveDraft draft) {
        return ApiResponse.ok(leaveRequestService.preview(draft));
    }

    @Operation(summary = "Send a leave request (full day, morning or afternoon); the direct manager approves")
    @PostMapping("/api/leave-requests")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<LeaveRequestResponse> submit(@Valid @RequestBody LeaveRequestCreate request) {
        return ApiResponse.ok(leaveRequestService.submit(request));
    }

    @Operation(summary = "My leave requests, latest start date first")
    @GetMapping("/api/leave-requests/me")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<List<LeaveRequestResponse>> mine() {
        return ApiResponse.ok(leaveRequestService.mine());
    }

    @Operation(summary = "One leave request with its approval and cancellation (requester, manager, HR)")
    @GetMapping("/api/leave-requests/{id}")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<LeaveRequestDetail> detail(@PathVariable UUID id) {
        return ApiResponse.ok(leaveRequestService.detail(id));
    }

    @Operation(summary = "Withdraw my request (or my cancellation) while it waits for approval")
    @PostMapping("/api/leave-requests/{id}/withdraw")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<LeaveRequestResponse> withdraw(@PathVariable UUID id,
                                                      @Valid @RequestBody(required = false) ReasonRequest body) {
        return ApiResponse.ok(leaveRequestService.withdraw(id, body == null ? null : body.reason()));
    }

    @Operation(summary = "Ask to cancel an approved leave; the direct manager approves, then the days are refunded")
    @PostMapping("/api/leave-requests/{id}/cancel")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<LeaveRequestResponse> cancel(@PathVariable UUID id,
                                                    @Valid @RequestBody CancelLeaveRequest body) {
        return ApiResponse.ok(leaveRequestService.cancel(id, body.reason()));
    }
}
