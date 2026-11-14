package com.hrmworkforce.backend.modules.timesheet.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceExplanationDtos.ExplanationResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceExplanationDtos.HrDecisionRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceExplanationDtos.SubmitRequest;
import com.hrmworkforce.backend.modules.timesheet.service.AttendanceExplanationService;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(name = "Attendance explanations")
@RestController
@RequestMapping("/api/attendance-explanations")
@RequiredArgsConstructor
public class AttendanceExplanationController {

    private final AttendanceExplanationService service;

    @Operation(summary = "Explain one of my past days (within 7 calendar days). A MISSING_OUT day goes to HR, "
            + "any other eligible day goes to the direct manager through the approval module")
    @PostMapping
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<ExplanationResponse> submit(@Valid @RequestBody SubmitRequest request) {
        return ApiResponse.ok(service.submit(request));
    }

    @Operation(summary = "Cancel my explanation while it is still waiting")
    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<ExplanationResponse> cancel(@PathVariable UUID id,
                                                   @RequestParam(required = false) String reason) {
        return ApiResponse.ok(service.cancel(id, reason));
    }

    @Operation(summary = "My explanations, newest first")
    @GetMapping("/me")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<List<ExplanationResponse>> mine() {
        return ApiResponse.ok(service.mine());
    }

    @Operation(summary = "HR queue: explanations of MISSING_OUT days waiting for HR, within the data scope")
    @GetMapping("/hr-queue")
    @PreAuthorize("hasAuthority('attendance:manage')")
    public ApiResponse<List<ExplanationResponse>> hrQueue() {
        return ApiResponse.ok(service.hrQueue());
    }

    @Operation(summary = "HR approves a MISSING_OUT explanation (reason required); the day is recomputed. "
            + "403 on your own day, 409 if someone handled it first")
    @PostMapping("/{id}/hr-approve")
    @PreAuthorize("hasAuthority('attendance:manage')")
    public ApiResponse<ExplanationResponse> hrApprove(@PathVariable UUID id,
                                                      @Valid @RequestBody HrDecisionRequest request) {
        return ApiResponse.ok(service.hrApprove(id, request.reason()));
    }

    @Operation(summary = "HR rejects a MISSING_OUT explanation (reason required); the day does not change")
    @PostMapping("/{id}/hr-reject")
    @PreAuthorize("hasAuthority('attendance:manage')")
    public ApiResponse<ExplanationResponse> hrReject(@PathVariable UUID id,
                                                     @Valid @RequestBody HrDecisionRequest request) {
        return ApiResponse.ok(service.hrReject(id, request.reason()));
    }
}
