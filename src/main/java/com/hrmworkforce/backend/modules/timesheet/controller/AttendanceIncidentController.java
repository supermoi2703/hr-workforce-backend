package com.hrmworkforce.backend.modules.timesheet.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceIncidentDtos.CancelRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceIncidentDtos.CancelResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceIncidentDtos.CreateRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceIncidentDtos.CreateResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.AttendanceIncidentDtos.IncidentView;
import com.hrmworkforce.backend.modules.timesheet.service.AttendanceIncidentService;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.YearMonth;
import java.util.List;
import java.util.UUID;

@Tag(name = "Attendance incidents")
@RestController
@RequestMapping("/api/attendance-incidents")
@PreAuthorize("hasAuthority('attendance:manage')")
@RequiredArgsConstructor
public class AttendanceIncidentController {

    private final AttendanceIncidentService incidentService;

    @Operation(summary = "Record a past office attendance incident and recalculate the affected timesheet days")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CreateResponse> create(@RequestBody CreateRequest request) {
        return ApiResponse.ok(incidentService.create(request));
    }

    @Operation(summary = "Cancel an attendance incident with a reason and recalculate the affected timesheet days")
    @PostMapping("/{id}/cancel")
    public ApiResponse<CancelResponse> cancel(@PathVariable UUID id, @RequestBody CancelRequest request) {
        return ApiResponse.ok(incidentService.cancel(id, request.reason()));
    }

    @Operation(summary = "List active and cancelled office attendance incidents overlapping a month (yyyy-MM)")
    @GetMapping
    public ApiResponse<List<IncidentView>> list(@RequestParam @DateTimeFormat(pattern = "uuuu-MM") YearMonth month,
                                                 @RequestParam(required = false) UUID officeId) {
        return ApiResponse.ok(incidentService.list(month, officeId));
    }
}
