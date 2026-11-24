package com.hrmworkforce.backend.modules.kpi.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.MyRatings;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.RatingRequest;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.RatingResponse;
import com.hrmworkforce.backend.modules.kpi.service.KpiRatingService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetPeriodService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

// PM chấm KPI theo dự án. Không cần quyền hệ thống: service kiểm PM của dự án trong tháng.
@Tag(name = "KPI")
@RestController
@RequestMapping("/api/kpi-ratings")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class KpiRatingController {

    private final KpiRatingService ratingService;

    @Operation(summary = "People I rate this month, by the projects I manage, with progress")
    @GetMapping("/mine")
    public ApiResponse<MyRatings> mine(@RequestParam String month) {
        return ApiResponse.ok(ratingService.mine(TimesheetPeriodService.parseMonth(month)));
    }

    @Operation(summary = "Rate (or re-rate) a person 1-5 on my project for a month")
    @PutMapping
    public ApiResponse<RatingResponse> rate(@Valid @RequestBody RatingRequest request) {
        return ApiResponse.ok(ratingService.rate(request));
    }
}
