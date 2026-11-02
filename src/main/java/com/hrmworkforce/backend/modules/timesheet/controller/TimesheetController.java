package com.hrmworkforce.backend.modules.timesheet.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.EmployeeTimesheet;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Tag(name = "Timesheet")
@RestController
@RequestMapping("/api/timesheet-days")
@RequiredArgsConstructor
public class TimesheetController {

    private final TimesheetService timesheetService;

    @Operation(summary = "Timesheet of one employee (default: me), day by day, recomputed on read")
    @GetMapping
    @PreAuthorize("hasAuthority('attendance:read')")
    public ApiResponse<EmployeeTimesheet> of(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @Parameter(description = "Default: the signed-in employee") @RequestParam(required = false) UUID employeeId) {
        return ApiResponse.ok(timesheetService.of(employeeId, from, to));
    }

    @Operation(summary = "Timesheets of everyone in the caller's data scope (team calendar, max 31 days)")
    @GetMapping("/team")
    @PreAuthorize("hasAuthority('attendance:read')")
    public ApiResponse<List<EmployeeTimesheet>> team(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @Parameter(description = "Required when the caller sees the whole company") @RequestParam(required = false)
            UUID officeId) {
        return ApiResponse.ok(timesheetService.team(from, to, officeId));
    }
}
