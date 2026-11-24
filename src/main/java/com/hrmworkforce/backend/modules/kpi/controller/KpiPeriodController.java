package com.hrmworkforce.backend.modules.kpi.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.ComputeResponse;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.PeriodDetail;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.PeriodResponse;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.ReasonRequest;
import com.hrmworkforce.backend.modules.kpi.dto.KpiDtos.TransitionRequest;
import com.hrmworkforce.backend.modules.kpi.service.KpiPeriodService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetPeriodService;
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

// Kỳ KPI của cả công ty (hợp đồng docs/de-xuat/kpi-api.md). Xem: kpi:read. Chuyển giai đoạn, tính lại, mở khóa: kpi:manage.
@Tag(name = "KPI")
@RestController
@RequestMapping("/api/kpi-periods")
@RequiredArgsConstructor
public class KpiPeriodController {

    private final KpiPeriodService periodService;

    @Operation(summary = "KPI months of a year with locking progress in my data scope")
    @GetMapping
    @PreAuthorize("hasAuthority('kpi:read')")
    public ApiResponse<List<PeriodResponse>> list(@RequestParam int year) {
        return ApiResponse.ok(periodService.list(year));
    }

    @Operation(summary = "One KPI month with locking progress by department in my data scope")
    @GetMapping("/{month}")
    @PreAuthorize("hasAuthority('kpi:read')")
    public ApiResponse<PeriodDetail> detail(@PathVariable String month) {
        return ApiResponse.ok(periodService.detail(TimesheetPeriodService.parseMonth(month)));
    }

    @Operation(summary = "Recompute the machine KPI of everyone for a month (opens the month if needed)")
    @PostMapping("/{month}/recompute")
    @PreAuthorize("hasAuthority('kpi:manage')")
    public ApiResponse<ComputeResponse> recompute(@PathVariable String month) {
        return ApiResponse.ok(periodService.recompute(TimesheetPeriodService.parseMonth(month)));
    }

    @Operation(summary = "Move a KPI month to the next stage: RATING, REVIEW or LOCKED")
    @PostMapping("/{month}/transition")
    @PreAuthorize("hasAuthority('kpi:manage')")
    public ApiResponse<PeriodResponse> transition(@PathVariable String month,
                                                  @Valid @RequestBody TransitionRequest request) {
        return ApiResponse.ok(periodService.transition(TimesheetPeriodService.parseMonth(month), request.status()));
    }

    @Operation(summary = "Reopen a locked KPI month while its payroll is not submitted for approval")
    @PostMapping("/{month}/unlock")
    @PreAuthorize("hasAuthority('kpi:manage')")
    public ApiResponse<PeriodResponse> unlock(@PathVariable String month,
                                              @Valid @RequestBody(required = false) ReasonRequest body) {
        return ApiResponse.ok(periodService.unlock(TimesheetPeriodService.parseMonth(month),
                body == null ? null : body.reason()));
    }
}
