package com.hrmworkforce.backend.modules.payroll.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollInputDtos.CreateRequest;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollInputDtos.DeleteRequest;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollInputDtos.InputView;
import com.hrmworkforce.backend.modules.payroll.dto.PayrollInputDtos.UpdateRequest;
import com.hrmworkforce.backend.modules.payroll.service.PayrollInputViewService;
import com.hrmworkforce.backend.modules.payroll.service.PayrollQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/*
 Khoản nhập lương, mỗi lần một dòng (D2). Quyền kiểm ở đây (PreAuthorize) và PayrollInputService kiểm lại cùng phạm vi,
 kỳ sửa được, lý do và giá trị; controller không lặp các kiểm đó.
 */
@Tag(name = "Payroll inputs")
@RestController
@RequestMapping("/api/payroll")
@RequiredArgsConstructor
public class PayrollInputController {

    private final PayrollInputViewService service;

    @Operation(summary = "Current inputs of a period (yyyy-MM), cut to the data scope of the caller. With employeeId "
            + "only that person (403 outside scope); includeHistory=true needs employeeId and also returns replaced "
            + "or deleted rows. 400 INVALID_PERIOD, 404 PAYROLL_PERIOD_NOT_FOUND")
    @GetMapping("/periods/{month}/inputs")
    @PreAuthorize("hasAuthority('payroll:read')")
    public ApiResponse<List<InputView>> list(@PathVariable String month,
                                             @RequestParam(required = false) UUID employeeId,
                                             @RequestParam(defaultValue = "false") boolean includeHistory) {
        return ApiResponse.ok(service.list(PayrollQueryService.parseMonth(month), employeeId, includeHistory));
    }

    @Operation(summary = "Add one input (BONUS, KPI_BONUS, ADJUST, OT hours, KPI coefficient). 201. "
            + "400 REASON_REQUIRED / VALIDATION_ERROR, 403 outside data scope, 404 PAYROLL_PERIOD_NOT_FOUND, "
            + "409 PAYROLL_PERIOD_LOCKED_FOR_INPUT (approved or waiting for approval), 409 PAYROLL_INPUT_EXISTS")
    @PostMapping("/periods/{month}/inputs")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize("hasAuthority('payroll:manage')")
    public ApiResponse<InputView> add(@PathVariable String month, @RequestBody CreateRequest request) {
        return ApiResponse.ok(service.add(PayrollQueryService.parseMonth(month), request));
    }

    @Operation(summary = "Edit an input: creates a new current row and keeps the old one as history. "
            + "400 REASON_REQUIRED / VALIDATION_ERROR, 404 PAYROLL_INPUT_NOT_FOUND, "
            + "409 PAYROLL_PERIOD_LOCKED_FOR_INPUT")
    @PutMapping("/inputs/{id}")
    @PreAuthorize("hasAuthority('payroll:manage')")
    public ApiResponse<InputView> update(@PathVariable UUID id, @RequestBody UpdateRequest request) {
        return ApiResponse.ok(service.update(id, request));
    }

    @Operation(summary = "Soft-delete an input with a reason. 400 REASON_REQUIRED, 404 PAYROLL_INPUT_NOT_FOUND, "
            + "409 PAYROLL_PERIOD_LOCKED_FOR_INPUT")
    @DeleteMapping("/inputs/{id}")
    @PreAuthorize("hasAuthority('payroll:manage')")
    public ApiResponse<Void> delete(@PathVariable UUID id, @RequestBody(required = false) DeleteRequest request) {
        service.delete(id, request == null ? null : request.reason());
        return ApiResponse.ok(null);
    }
}
