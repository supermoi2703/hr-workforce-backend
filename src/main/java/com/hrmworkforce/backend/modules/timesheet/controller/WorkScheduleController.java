package com.hrmworkforce.backend.modules.timesheet.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.MyWorkScheduleResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.ShiftChangeCreateRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetDtos.ShiftChangeResponse;
import com.hrmworkforce.backend.modules.timesheet.service.ShiftChangeService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@Tag(name = "Work schedule")
@RestController
@RequiredArgsConstructor
public class WorkScheduleController {

    private final ShiftChangeService shiftChangeService;

    @Operation(summary = "My working hours today, upcoming change, pending request and allowed start times")
    @GetMapping("/api/work-schedules/me")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<MyWorkScheduleResponse> mySchedule() {
        return ApiResponse.ok(shiftChangeService.mySchedule());
    }

    @Operation(summary = "Register my own start time (null = back to the office hours); the direct manager approves")
    @PostMapping("/api/shift-change-requests")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<ShiftChangeResponse> submit(@Valid @RequestBody ShiftChangeCreateRequest request) {
        return ApiResponse.ok(shiftChangeService.submit(request));
    }

    @Operation(summary = "My schedule requests, newest first")
    @GetMapping("/api/shift-change-requests/me")
    @PreAuthorize("hasAuthority('attendance:punch')")
    public ApiResponse<List<ShiftChangeResponse>> mine() {
        return ApiResponse.ok(shiftChangeService.mine());
    }
}
