package com.hrmworkforce.backend.modules.overtime.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.AssignRequest;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.ClaimDraft;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.ClaimRequest;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.MyOvertime;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.OvertimeRequestResponse;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.OvertimeUsage;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.ReasonRequest;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeStatus;
import com.hrmworkforce.backend.modules.overtime.service.OvertimeReadService;
import com.hrmworkforce.backend.modules.overtime.service.OvertimeService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetPeriodService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

/*
 Làm thêm giờ trong dự án (hợp đồng: docs/de-xuat/ot-kpi-api.md). Ai làm được gì kiểm ở service theo vai trò trong dự án
 (PM, thành viên) và chính chủ; danh sách HR cần overtime:read. Duyệt khai báo dùng API chung /api/approvals.
 */
@Tag(name = "Overtime")
@RestController
@RequestMapping("/api/overtime")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class OvertimeController {

    private final OvertimeService overtimeService;
    private final OvertimeReadService readService;

    @Operation(summary = "PM assigns overtime on a task to the person working on it; the employee accepts or declines")
    @PostMapping("/assignments")
    public ApiResponse<OvertimeRequestResponse> assign(@Valid @RequestBody AssignRequest request) {
        return ApiResponse.ok(overtimeService.assign(request));
    }

    @Operation(summary = "Declare my overtime on one of my tasks; the PM approves (empty times: filled from punches)")
    @PostMapping("/claims")
    public ApiResponse<OvertimeRequestResponse> claim(@Valid @RequestBody ClaimRequest request) {
        return ApiResponse.ok(overtimeService.claim(request));
    }

    @Operation(summary = "Accept overtime assigned to me, before it starts")
    @PostMapping("/{id}/accept")
    public ApiResponse<OvertimeRequestResponse> accept(@PathVariable UUID id) {
        return ApiResponse.ok(overtimeService.accept(id));
    }

    @Operation(summary = "Decline overtime assigned to me, before it starts")
    @PostMapping("/{id}/decline")
    public ApiResponse<OvertimeRequestResponse> decline(@PathVariable UUID id,
                                                        @Valid @RequestBody(required = false) ReasonRequest body) {
        return ApiResponse.ok(overtimeService.decline(id, body == null ? null : body.reason()));
    }

    @Operation(summary = "PM cancels assigned overtime before it starts, or the employee withdraws a pending claim")
    @PostMapping("/{id}/cancel")
    public ApiResponse<OvertimeRequestResponse> cancel(@PathVariable UUID id,
                                                       @Valid @RequestBody(required = false) ReasonRequest body) {
        return ApiResponse.ok(overtimeService.cancel(id, body == null ? null : body.reason()));
    }

    @Operation(summary = "My overtime in a month, with the hours used against the caps")
    @GetMapping("/me")
    public ApiResponse<MyOvertime> mine(@RequestParam String month) {
        return ApiResponse.ok(readService.mine(TimesheetPeriodService.parseMonth(month)));
    }

    @Operation(summary = "Suggest my tasks and an overtime window for a day from my punches")
    @GetMapping("/claim-draft")
    public ApiResponse<ClaimDraft> claimDraft(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                              LocalDate date) {
        return ApiResponse.ok(readService.claimDraft(date));
    }

    @Operation(summary = "Overtime used by a person in the month and year of a date, with the caps (self or PM)")
    @GetMapping("/usage")
    public ApiResponse<OvertimeUsage> usage(@RequestParam UUID employeeId,
                                            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                            LocalDate date) {
        return ApiResponse.ok(readService.usage(employeeId, date));
    }

    @Operation(summary = "Overtime of everyone in the data scope in a month (HR report)")
    @GetMapping
    @PreAuthorize("hasAuthority('overtime:read')")
    public ApiResponse<PageResponse<OvertimeRequestResponse>> list(
            @RequestParam String month, @RequestParam(required = false) UUID officeId,
            @RequestParam(required = false) OvertimeStatus status,
            @PageableDefault(size = 50, sort = {"workDate", "startAt"}, direction = Sort.Direction.ASC)
            Pageable pageable) {
        return ApiResponse.ok(readService.list(TimesheetPeriodService.parseMonth(month), officeId, status,
                pageable));
    }

    @Operation(summary = "One overtime request (employee, creator, project manager or HR with overtime:read)")
    @GetMapping("/{id}")
    public ApiResponse<OvertimeRequestResponse> detail(@PathVariable UUID id) {
        return ApiResponse.ok(readService.detail(id));
    }
}
