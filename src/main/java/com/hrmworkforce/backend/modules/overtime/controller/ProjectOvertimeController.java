package com.hrmworkforce.backend.modules.overtime.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.overtime.dto.OvertimeDtos.OvertimeRequestResponse;
import com.hrmworkforce.backend.modules.overtime.service.OvertimeReadService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetPeriodService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

// Danh sách làm thêm giờ của một dự án: PM hiện tại, hoặc HR có overtime:read (cắt theo phạm vi).
@Tag(name = "Overtime")
@RestController
@RequiredArgsConstructor
public class ProjectOvertimeController {

    private final OvertimeReadService readService;

    @Operation(summary = "Overtime of a project in a month (project manager)")
    @GetMapping("/api/projects/{projectId}/overtime")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<OvertimeRequestResponse>> ofProject(@PathVariable UUID projectId,
                                                                @RequestParam String month) {
        return ApiResponse.ok(readService.ofProject(projectId, TimesheetPeriodService.parseMonth(month)));
    }
}
