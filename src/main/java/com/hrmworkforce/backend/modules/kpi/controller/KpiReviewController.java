package com.hrmworkforce.backend.modules.kpi.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.AdjustRequest;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.MyKpi;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.ReasonRequest;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.ReviewDetail;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.ReviewRow;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.TeamReviews;
import com.hrmworkforce.backend.modules.kpi.enums.KpiReviewStatus;
import com.hrmworkforce.backend.modules.kpi.service.KpiReviewService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetPeriodService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/*
 Dòng KPI từng người. Sếp trực tiếp xem / sửa / khóa và nhân viên xem của mình: service kiểm theo sơ đồ tổ chức và chính
 chủ. Danh sách HR: kpi:read trong phạm vi dữ liệu. Mở khóa: kpi:manage (HR công ty).
 */
@Tag(name = "KPI")
@RestController
@RequestMapping("/api/kpi-reviews")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class KpiReviewController {

    private final KpiReviewService reviewService;

    @Operation(summary = "My KPI for a month (numbers and counted tasks once it is locked)")
    @GetMapping("/me")
    public ApiResponse<MyKpi> mine(@RequestParam String month) {
        return ApiResponse.ok(reviewService.mine(TimesheetPeriodService.parseMonth(month)));
    }

    @Operation(summary = "KPI of my direct reports for a month")
    @GetMapping("/team")
    public ApiResponse<TeamReviews> team(@RequestParam String month) {
        return ApiResponse.ok(reviewService.team(TimesheetPeriodService.parseMonth(month)));
    }

    @Operation(summary = "KPI of everyone in my data scope for a month (HR)")
    @GetMapping
    @PreAuthorize("hasAuthority('kpi:read')")
    public ApiResponse<PageResponse<ReviewRow>> list(@RequestParam String month,
                                                     @RequestParam(required = false) UUID officeId,
                                                     @RequestParam(required = false) UUID departmentId,
                                                     @RequestParam(required = false) KpiReviewStatus status,
                                                     @PageableDefault(size = 50) Pageable pageable) {
        return ApiResponse.ok(reviewService.list(TimesheetPeriodService.parseMonth(month), officeId, departmentId,
                status, pageable));
    }

    @Operation(summary = "One KPI review with counted tasks and project manager ratings")
    @GetMapping("/{id}")
    public ApiResponse<ReviewDetail> detail(@PathVariable UUID id) {
        return ApiResponse.ok(reviewService.detail(id));
    }

    @Operation(summary = "Direct manager sets (or clears) the final coefficient with a reason")
    @PutMapping("/{id}/adjustment")
    public ApiResponse<ReviewRow> adjust(@PathVariable UUID id, @Valid @RequestBody AdjustRequest request) {
        return ApiResponse.ok(reviewService.adjust(id, request));
    }

    @Operation(summary = "Direct manager locks the KPI review (after HR locked the timesheet period)")
    @PostMapping("/{id}/lock")
    public ApiResponse<ReviewRow> lock(@PathVariable UUID id) {
        return ApiResponse.ok(reviewService.lock(id));
    }

    @Operation(summary = "Company HR unlocks a KPI review while the payroll is not submitted for approval")
    @PostMapping("/{id}/unlock")
    @PreAuthorize("hasAuthority('kpi:manage')")
    public ApiResponse<ReviewRow> unlock(@PathVariable UUID id,
                                         @Valid @RequestBody(required = false) ReasonRequest body) {
        return ApiResponse.ok(reviewService.unlock(id, body == null ? null : body.reason()));
    }
}
