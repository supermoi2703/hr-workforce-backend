package com.hrmworkforce.backend.modules.timesheet.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.LateChangeRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.LateChangeResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.LockCheckResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.LockResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.OfficeClosingRow;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.PeriodRow;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.PeriodStatusResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.ReopenOfficeRequest;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetLateChangeService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetOfficeClosingService;
import com.hrmworkforce.backend.modules.timesheet.service.TimesheetPeriodService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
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
 Kỳ công và thay đổi muộn. Cùng tiền tố /api/timesheet-days với các controller timesheet khác (đặc tả đề xuất
 /api/timesheet; thống nhất với code hiện có, giả định G16). Không có đường mở lại kỳ (TS-49): không có unlock, không có
 PUT / DELETE kỳ.
 */
@Tag(name = "Timesheet periods")
@RestController
@RequestMapping("/api/timesheet-days")
@RequiredArgsConstructor
public class TimesheetPeriodController {

    private final TimesheetPeriodService periodService;
    private final TimesheetLateChangeService lateChangeService;
    private final TimesheetOfficeClosingService officeClosingService;

    @Operation(summary = "The 12 timesheet periods of a year with status and blocker count (lazily created)")
    @GetMapping("/periods")
    @PreAuthorize("hasAuthority('attendance:manage')")
    public ApiResponse<List<PeriodRow>> periods(@RequestParam int year) {
        return ApiResponse.ok(periodService.list(year));
    }

    @Operation(summary = "Status of one period (yyyy-MM) for any signed-in employee: no locker, no summary")
    @GetMapping("/periods/{month}/status")
    public ApiResponse<PeriodStatusResponse> status(@PathVariable String month) {
        return ApiResponse.ok(periodService.status(month));
    }

    @Operation(summary = "Read-only check before closing: unclosed offices, blockers and warnings, "
            + "cut to the caller's data scope")
    @GetMapping("/periods/{month}/lock-check")
    @PreAuthorize("hasAuthority('attendance:manage')")
    public ApiResponse<LockCheckResponse> lockCheck(@PathVariable String month) {
        return ApiResponse.ok(periodService.lockCheck(month));
    }

    @Operation(summary = "Lock a period after every office has closed. Company-wide scope only. "
            + "Second call returns alreadyLocked; 409 LOCK_BLOCKED_MISSING_OUT / PERIOD_LOCK_IN_PROGRESS / "
            + "PERIOD_NOT_ENDED / OFFICES_NOT_CLOSED")
    @PostMapping("/periods/{month}/lock")
    @PreAuthorize("hasAuthority('attendance:manage')")
    public ApiResponse<LockResponse> lock(@PathVariable String month) {
        return ApiResponse.ok(periodService.lock(month));
    }

    @Operation(summary = "List timesheet office closings for the month and the caller's office scope")
    @GetMapping("/periods/{month}/offices")
    @PreAuthorize("hasAuthority('attendance:manage')")
    public ApiResponse<List<OfficeClosingRow>> offices(@PathVariable String month) {
        return ApiResponse.ok(officeClosingService.list(month));
    }

    @Operation(summary = "Close or supplement an office timesheet after month end if there are no missing check-outs, "
            + "pending overtime requests or unanswered disputes")
    @PostMapping("/periods/{month}/offices/{officeId}/close")
    @PreAuthorize("hasAuthority('attendance:manage')")
    public ApiResponse<OfficeClosingRow> closeOffice(@PathVariable String month, @PathVariable UUID officeId) {
        return ApiResponse.ok(officeClosingService.close(month, officeId));
    }

    @Operation(summary = "Return an office timesheet before the period is locked, with a mandatory reason. "
            + "Company-wide scope only")
    @PostMapping("/periods/{month}/offices/{officeId}/reopen")
    @PreAuthorize("hasAuthority('attendance:manage')")
    public ApiResponse<OfficeClosingRow> reopenOffice(@PathVariable String month, @PathVariable UUID officeId,
                                                       @Valid @RequestBody ReopenOfficeRequest request) {
        return ApiResponse.ok(officeClosingService.reopen(month, officeId, request.reason()));
    }

    @Operation(summary = "Record a late-change flag for a day of a LOCKED period (payroll turns it into ADJUST). "
            + "409 PERIOD_NOT_LOCKED when the period is open, 403 on your own day")
    @PostMapping("/late-changes")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('attendance:manage')")
    public ApiResponse<LateChangeResponse> createLateChange(@Valid @RequestBody LateChangeRequest request) {
        return ApiResponse.ok(lateChangeService.create(request));
    }

    @Operation(summary = "Late-change flags of a month (yyyy-MM); consumed=false keeps only those payroll has not used")
    @GetMapping("/late-changes")
    @PreAuthorize("hasAuthority('attendance:manage')")
    public ApiResponse<List<LateChangeResponse>> lateChanges(@RequestParam String month,
                                                             @RequestParam(required = false) Boolean consumed) {
        return ApiResponse.ok(lateChangeService.list(parseMonth(month), Boolean.FALSE.equals(consumed)));
    }

    private static YearMonth parseMonth(String month) {
        return TimesheetPeriodService.parseMonth(month);
    }
}
