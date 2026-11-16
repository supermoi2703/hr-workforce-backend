package com.hrmworkforce.backend.modules.payroll.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.CalculateResponse;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.PayslipDetail;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.PeriodDetail;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.PeriodRow;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.RevokeRequest;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.SheetResponse;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.SubmitRequest;
import com.hrmworkforce.backend.modules.payroll.service.PayrollPeriodService;
import com.hrmworkforce.backend.modules.payroll.service.PayrollQueryService;
import com.hrmworkforce.backend.modules.payroll.service.PayrollSubmissionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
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

/*
 Kỳ lương và bảng lương (bước D1). Tháng là yyyy-MM, sai định dạng thì 400 INVALID_PERIOD. Quyền kiểm ở controller và
 service kiểm lại. Tính lương chạy đồng bộ (giả định: 300 người khoảng 1 giây; đặc tả gợi ý 202 kèm tiến trình).
 */
@Tag(name = "Payroll")
@RestController
@RequestMapping("/api/payroll/periods")
@RequiredArgsConstructor
public class PayrollController {

    private final PayrollPeriodService periodService;
    private final PayrollQueryService queryService;
    private final PayrollSubmissionService submissionService;

    @Operation(summary = "Payroll periods of a year with status, payslip count, publish date and complaint deadline. "
            + "grossTotal and netTotal are null unless the caller has company-wide data scope. "
            + "400 INVALID_PERIOD for a year out of range")
    @GetMapping
    @PreAuthorize("hasAuthority('payroll:read')")
    public ApiResponse<List<PeriodRow>> list(@RequestParam int year) {
        return ApiResponse.ok(queryService.periods(year));
    }

    @Operation(summary = "One period (yyyy-MM): milestones, pending approval flag, status log and suggested next "
            + "actions (hints only). 400 INVALID_PERIOD, 404 PAYROLL_PERIOD_NOT_FOUND")
    @GetMapping("/{month}")
    @PreAuthorize("hasAuthority('payroll:read')")
    public ApiResponse<PeriodDetail> get(@PathVariable String month) {
        return ApiResponse.ok(queryService.detail(PayrollQueryService.parseMonth(month)));
    }

    @Operation(summary = "Open the payroll period of a month. 201; 409 PAYROLL_PERIOD_EXISTS; 400 INVALID_PERIOD")
    @PostMapping("/{month}/open")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('payroll:manage')")
    public ApiResponse<PeriodDetail> open(@PathVariable String month) {
        YearMonth ym = PayrollQueryService.parseMonth(month);
        periodService.open(ym);
        return ApiResponse.ok(queryService.detail(ym));
    }

    @Operation(summary = "OPEN to LOCKED. 409 PERIOD_NOT_LOCKED when the timesheet period is not locked, "
            + "409 PAYROLL_INVALID_TRANSITION, 404 PAYROLL_PERIOD_NOT_FOUND")
    @PostMapping("/{month}/lock")
    @PreAuthorize("hasAuthority('payroll:manage')")
    public ApiResponse<PeriodDetail> lock(@PathVariable String month) {
        YearMonth ym = PayrollQueryService.parseMonth(month);
        periodService.lock(ym);
        return ApiResponse.ok(queryService.detail(ym));
    }

    @Operation(summary = "Calculate (or recalculate) the period, synchronously: counts of payslips, warnings, errors "
            + "and skipped people; totals only for company-wide scope. 409 PAYROLL_INVALID_TRANSITION, "
            + "PAYROLL_CALC_IN_PROGRESS, PAYROLL_PERIOD_LOCKED_FOR_INPUT (waiting for approval)")
    @PostMapping("/{month}/calculate")
    @PreAuthorize("hasAuthority('payroll:manage')")
    public ApiResponse<CalculateResponse> calculate(@PathVariable String month) {
        return ApiResponse.ok(queryService.calculate(PayrollQueryService.parseMonth(month)));
    }

    @Operation(summary = "Send a CALCULATED period for approval (one step, approvers are the other HR_COMPANY "
            + "accounts). The period stays CALCULATED while waiting; approve or reject through /api/approvals. "
            + "403 without company-wide manage, 409 PAYROLL_INVALID_TRANSITION (not CALCULATED), "
            + "409 PAYROLL_PERIOD_LOCKED_FOR_INPUT (already waiting), 409 PAYROLL_NO_APPROVER")
    @PostMapping("/{month}/submit")
    @PreAuthorize("hasAuthority('payroll:manage')")
    public ApiResponse<PeriodDetail> submit(@PathVariable String month,
                                            @RequestBody(required = false) SubmitRequest request) {
        YearMonth ym = PayrollQueryService.parseMonth(month);
        submissionService.submit(ym, request == null ? null : request.note());
        return ApiResponse.ok(queryService.detail(ym));
    }

    @Operation(summary = "Revoke an approval before publishing: APPROVED back to CALCULATED, reason of at least 10 "
            + "characters. 400 REASON_REQUIRED, 409 PAYROLL_INVALID_TRANSITION (not APPROVED, e.g. already published)")
    @PostMapping("/{month}/revoke-approval")
    @PreAuthorize("hasAuthority('payroll:approve')")
    public ApiResponse<PeriodDetail> revokeApproval(@PathVariable String month,
                                                    @RequestBody(required = false) RevokeRequest request) {
        YearMonth ym = PayrollQueryService.parseMonth(month);
        periodService.revokeApproval(ym, request == null ? null : request.reason());
        return ApiResponse.ok(queryService.detail(ym));
    }

    @Operation(summary = "Publish an APPROVED period and set the complaint deadline. "
            + "409 PAYROLL_INVALID_TRANSITION otherwise")
    @PostMapping("/{month}/publish")
    @PreAuthorize("hasAuthority('payroll:manage')")
    public ApiResponse<PeriodDetail> publish(@PathVariable String month) {
        YearMonth ym = PayrollQueryService.parseMonth(month);
        periodService.publish(ym);
        return ApiResponse.ok(queryService.detail(ym));
    }

    @Operation(summary = "Close a PUBLISHED period. 409 PAYROLL_CLOSE_BLOCKED before the complaint deadline or while "
            + "complaints are open, 409 PAYROLL_INVALID_TRANSITION otherwise")
    @PostMapping("/{month}/close")
    @PreAuthorize("hasAuthority('payroll:manage')")
    public ApiResponse<PeriodDetail> close(@PathVariable String month) {
        YearMonth ym = PayrollQueryService.parseMonth(month);
        periodService.close(ym);
        return ApiResponse.ok(queryService.detail(ym));
    }

    @Operation(summary = "Payroll sheet of a period: server-side paging (size capped at 100, ordered by employee id) "
            + "and totals over the filter. Cut to the caller's data scope; an officeId outside it is 403. "
            + "Viewing is audited without amounts. departmentId and q are resolved through the employee module")
    @GetMapping("/{month}/payslips")
    @PreAuthorize("hasAuthority('payroll:read')")
    public ApiResponse<SheetResponse> sheet(@PathVariable String month,
                                            @RequestParam(defaultValue = "0") int page,
                                            @RequestParam(defaultValue = "20") int size,
                                            @RequestParam(required = false) UUID officeId,
                                            @RequestParam(required = false) UUID departmentId,
                                            @RequestParam(required = false) Boolean hasWarning,
                                            @RequestParam(required = false) String q) {
        return ApiResponse.ok(queryService.sheet(PayrollQueryService.parseMonth(month), page, size, officeId,
                departmentId, hasWarning, q));
    }

    @Operation(summary = "Full payslip of one employee with its lines. 404 PAYSLIP_NOT_FOUND when there is no payslip "
            + "or it is outside the data scope. Viewing someone else's payslip is audited without amounts")
    @GetMapping("/{month}/payslips/{employeeId}")
    @PreAuthorize("hasAuthority('payroll:read')")
    public ApiResponse<PayslipDetail> payslip(@PathVariable String month, @PathVariable UUID employeeId) {
        return ApiResponse.ok(queryService.payslip(PayrollQueryService.parseMonth(month), employeeId));
    }
}
