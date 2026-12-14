package com.hrmworkforce.backend.modules.timesheet.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetConfirmationDtos.ConfirmationSummary;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetConfirmationDtos.HandleRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetConfirmationDtos.MyConfirmationResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetConfirmationDtos.RespondRequest;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetConfirmationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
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

import java.util.UUID;

/*
 Nhân viên xác nhận / thắc mắc bảng công tháng; HR xem và trả lời thắc mắc.
 */
@Tag(name = "Timesheet confirmations")
@RestController
@RequestMapping("/api/timesheet-days")
@RequiredArgsConstructor
public class TimesheetConfirmationController {

    private final TimesheetConfirmationService service;

    @Operation(summary = "My answer about a monthly timesheet and whether I can still answer")
    @GetMapping("/periods/{month}/my-confirmation")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<MyConfirmationResponse> mine(@PathVariable String month) {
        return ApiResponse.ok(service.mine(month));
    }

    @Operation(summary = "Confirm or dispute my monthly timesheet (after month end and before office closing)")
    @PostMapping("/periods/{month}/my-confirmation")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<MyConfirmationResponse> respond(@PathVariable String month,
                                                       @Valid @RequestBody RespondRequest request) {
        return ApiResponse.ok(service.respond(month, request));
    }

    @Operation(summary = "Counts and disputes of a month, limited to the caller's data scope")
    @GetMapping("/periods/{month}/confirmations")
    @PreAuthorize("hasAuthority('attendance:manage')")
    public ApiResponse<ConfirmationSummary> summary(
            @PathVariable String month,
            @Parameter(description = "Filter the dispute list by current office. Counts stay scoped to the caller.")
            @RequestParam(required = false) UUID officeId) {
        return ApiResponse.ok(service.summary(month, officeId));
    }

    @Operation(summary = "Record how HR handled a dispute")
    @PostMapping("/confirmations/{id}/handle")
    @PreAuthorize("hasAuthority('attendance:manage')")
    public ApiResponse<Void> handle(@PathVariable UUID id, @Valid @RequestBody HandleRequest request) {
        service.handle(id, request.note());
        return ApiResponse.ok(null);
    }
}
