package com.hrmworkforce.backend.modules.payroll.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollMailDtos.MailPreview;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollMailDtos.MailQueued;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollMailDtos.MailRequest;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollMailDtos.MailStatusResponse;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollMailDtos.RetryRequest;
import com.hrmworkforce.backend.modules.payroll.service.PayrollQueryService;
import com.hrmworkforce.backend.modules.payroll.service.PayslipMailService;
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

/*
 Gửi mail thông báo phiếu lương (M-L8). Mail chỉ có thông báo, hạn phản hồi và link, không có số tiền. Việc gửi thật chạy
 sau khi giao dịch xếp hàng commit, nên 202 chỉ nói số người đã xếp hàng; xem kết quả ở /mail/status.
 */
@Tag(name = "Payroll")
@RestController
@RequestMapping("/api/payroll/periods")
@RequiredArgsConstructor
public class PayrollMailController {

    private final PayslipMailService mailService;

    @Operation(summary = "Queue payslip notification mails (link only, no amounts) of a PUBLISHED period. "
            + "optional intro (max 300 characters) opens the mail. scope ALL skips people already SENT; scope IDS needs employeeIds (only people with a payslip). "
            + "202 with the number queued; 409 PERIOD_NOT_PUBLISHED, 404 PAYROLL_PERIOD_NOT_FOUND, "
            + "403 without company-wide payroll:manage")
    @PostMapping("/{month}/mail")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize("hasAuthority('payroll:manage')")
    public ApiResponse<MailQueued> send(@PathVariable String month, @RequestBody(required = false) MailRequest request) {
        return ApiResponse.ok(mailService.queue(PayrollQueryService.parseMonth(month), request));
    }

    @Operation(summary = "Per-person mail status of a period (masked email, status, short error, attempts, sentAt) "
            + "and counts per status, cut to the caller's data scope. Size capped at 100")
    @GetMapping("/{month}/mail/status")
    @PreAuthorize("hasAnyAuthority('payroll:read','payroll:manage')")
    public ApiResponse<MailStatusResponse> status(@PathVariable String month,
                                                  @RequestParam(defaultValue = "0") int page,
                                                  @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(mailService.status(PayrollQueryService.parseMonth(month), page, size));
    }

    @Operation(summary = "Preview the notification mail (sample name, nothing is sent or logged). intro is optional "
            + "(max 300 characters). 409 PERIOD_NOT_PUBLISHED")
    @GetMapping("/{month}/mail/preview")
    @PreAuthorize("hasAuthority('payroll:manage')")
    public ApiResponse<MailPreview> preview(@PathVariable String month,
                                            @RequestParam(required = false) String intro) {
        return ApiResponse.ok(mailService.preview(PayrollQueryService.parseMonth(month), intro));
    }

    @Operation(summary = "Queue the FAILED mails again (only the given employeeIds when present). 202 with the number "
            + "queued; 409 PERIOD_NOT_PUBLISHED")
    @PostMapping("/{month}/mail/retry")
    @ResponseStatus(HttpStatus.ACCEPTED)
    @PreAuthorize("hasAuthority('payroll:manage')")
    public ApiResponse<MailQueued> retry(@PathVariable String month,
                                         @RequestBody(required = false) RetryRequest request) {
        return ApiResponse.ok(mailService.retry(PayrollQueryService.parseMonth(month),
                request == null ? null : request.employeeIds()));
    }
}
