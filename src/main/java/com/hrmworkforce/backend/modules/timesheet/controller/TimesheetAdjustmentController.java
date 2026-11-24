package com.hrmworkforce.backend.modules.timesheet.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetAdjustmentDtos.AdjustmentRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetAdjustmentDtos.AdjustmentResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetAdjustmentDtos.HistoryItem;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetAdjustmentService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetHistoryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Tag(name = "Timesheet adjustments")
@RestController
@RequestMapping("/api/timesheet-days")
@RequiredArgsConstructor
public class TimesheetAdjustmentController {

    private final TimesheetAdjustmentService adjustmentService;
    private final TimesheetHistoryService historyService;

    @Operation(summary = "Adjust a past working day by paid units, HH:mm times, or clearing the override",
            description = "Requires a reason. Send currentAdjustmentId from the day to replace an existing adjustment.")
    @PostMapping("/adjustments")
    @PreAuthorize("hasAuthority('attendance:manage')")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AdjustmentResponse> adjust(@RequestBody AdjustmentRequest request) {
        return ApiResponse.ok(adjustmentService.adjust(request));
    }

    @Operation(summary = "Read a timesheet day's history, newest first, as its owner or HR within their scope")
    @GetMapping("/{employeeId}/{date}/history")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<HistoryItem>> history(@PathVariable UUID employeeId,
            @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ApiResponse.ok(historyService.history(employeeId, date));
    }
}
