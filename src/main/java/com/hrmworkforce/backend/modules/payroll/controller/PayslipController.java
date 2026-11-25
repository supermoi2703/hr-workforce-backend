package com.hrmworkforce.backend.modules.payroll.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.ComplaintView;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.FeedbackRequest;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.FeedbackView;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.MyPayslip;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.MyPeriod;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollDtos.ResolveRequest;
import com.hrmworkforce.backend.modules.payroll.enums.FeedbackStatus;
import com.hrmworkforce.backend.modules.payroll.service.PayrollQueryService;
import com.hrmworkforce.backend.modules.payroll.service.PayslipFeedbackService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/*
 Phiếu lương của tôi, phản hồi và xử lý thắc mắc (D4). Đường "me" chỉ cần đăng nhập, nhân viên lấy từ token (không có
 tham số chỉ người khác). Xử lý thắc mắc chỉ dành cho HR_COMPANY có payroll:manage và phạm vi toàn công ty.
 */
@Tag(name = "Payslips")
@RestController
@RequestMapping("/api/payroll")
@RequiredArgsConstructor
public class PayslipController {

    private final PayslipFeedbackService service;

    @Operation(summary = "My periods that are PUBLISHED or CLOSED and have a payslip for me, with the complaint "
            + "deadline and my answer status")
    @GetMapping("/me/periods")
    @PreAuthorize("isAuthenticated()")
    public ApiResponse<List<MyPeriod>> myPeriods() {
        return ApiResponse.ok(service.myPeriods());
    }

    @Operation(summary = "My payslip of a month (yyyy-MM) with my feedback and canRespond. Cache-Control: no-store. "
            + "One 404 PAYSLIP_NOT_FOUND when the period is not published, does not exist or I have no payslip")
    @GetMapping("/me/payslips/{month}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<MyPayslip>> myPayslip(@PathVariable String month) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(ApiResponse.ok(service.myPayslip(PayrollQueryService.parseMonth(month))));
    }

    @Operation(summary = "Confirm (CONFIRM) or dispute (DISPUTE, note of 10 to 500 characters) my payslip. 201. "
            + "404 PAYSLIP_NOT_FOUND, 409 FEEDBACK_EXPIRED (past the deadline or period closed), "
            + "409 FEEDBACK_ALREADY_SENT, 400 VALIDATION_ERROR")
    @PostMapping("/me/payslips/{month}/feedback")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<FeedbackView>> feedback(@PathVariable String month,
                                                              @RequestBody FeedbackRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(ApiResponse.ok(service.respond(PayrollQueryService.parseMonth(month), request)));
    }

    @Operation(summary = "Complaints (DISPUTE) of a period, optionally by status (OPEN, RESOLVED); server paging, size "
            + "capped at 100. Needs HR_COMPANY with company-wide payroll:manage. 404 PAYROLL_PERIOD_NOT_FOUND")
    @GetMapping("/complaints")
    @PreAuthorize("hasAuthority('payroll:manage')")
    public ApiResponse<PageResponse<ComplaintView>> complaints(@RequestParam String month,
                                                               @RequestParam(required = false) FeedbackStatus status,
                                                               @RequestParam(defaultValue = "0") int page,
                                                               @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(service.complaints(PayrollQueryService.parseMonth(month), status, page, size));
    }

    @Operation(summary = "One complaint without amounts (call the payslip API for those). "
            + "404 COMPLAINT_NOT_FOUND (also for a CONFIRM feedback)")
    @GetMapping("/complaints/{id}")
    @PreAuthorize("hasAuthority('payroll:manage')")
    public ApiResponse<ComplaintView> complaint(@PathVariable UUID id) {
        return ApiResponse.ok(service.complaint(id));
    }

    @Operation(summary = "Resolve a complaint. Reason of at least 10 characters for both decisions. ACCEPTED needs "
            + "adjustAmount (non-zero) and targetMonth (another period) and creates an ADJUST there in the same "
            + "transaction. 400 REASON_REQUIRED / VALIDATION_ERROR, 404 COMPLAINT_NOT_FOUND / "
            + "PAYROLL_PERIOD_NOT_FOUND (target), 409 COMPLAINT_ALREADY_RESOLVED, "
            + "409 PAYROLL_PERIOD_LOCKED_FOR_INPUT (target approved, published, closed or waiting for approval)")
    @PostMapping("/complaints/{id}/resolve")
    @PreAuthorize("hasAuthority('payroll:manage')")
    public ApiResponse<ComplaintView> resolve(@PathVariable UUID id, @RequestBody ResolveRequest request) {
        return ApiResponse.ok(service.resolve(id, request));
    }
}
