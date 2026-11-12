package com.hrmworkforce.backend.modules.transfer.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.transfer.dto.TransferDtos.CancelTransferRequest;
import com.hrmworkforce.backend.modules.transfer.dto.TransferDtos.CreateTransferRequest;
import com.hrmworkforce.backend.modules.transfer.dto.TransferDtos.CreatedTransfer;
import com.hrmworkforce.backend.modules.transfer.dto.TransferDtos.TransferResponse;
import com.hrmworkforce.backend.modules.transfer.service.TransferService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(name = "Transfers")
@RestController
@RequiredArgsConstructor
public class TransferController {

    private final TransferService transferService;

    @Operation(summary = "Propose a transfer; the profile changes on the effective date once approved")
    @PreAuthorize("hasAuthority('" + PermissionCodes.EMPLOYEE_TRANSFER + "')")
    @PostMapping("/api/transfers")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CreatedTransfer> create(@Valid @RequestBody CreateTransferRequest request) {
        return ApiResponse.ok(transferService.create(request));
    }

    @Operation(summary = "A transfer, within the caller's data scope")
    @PreAuthorize("hasAuthority('" + PermissionCodes.EMPLOYEE_READ + "')")
    @GetMapping("/api/transfers/{id}")
    public ApiResponse<TransferResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(transferService.get(id));
    }

    @Operation(summary = "Cancel an approved transfer that has not taken effect (a pending one is withdrawn in approvals)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.EMPLOYEE_MANAGE + "')")
    @PostMapping("/api/transfers/{id}/cancel")
    public ApiResponse<TransferResponse> cancel(@PathVariable UUID id,
                                                @Valid @RequestBody CancelTransferRequest request) {
        return ApiResponse.ok(transferService.cancel(id, request.reason()));
    }

    @Operation(summary = "Work history of an employee: every transfer proposed, newest first")
    @PreAuthorize("hasAuthority('" + PermissionCodes.EMPLOYEE_READ + "')")
    @GetMapping("/api/employees/{employeeId}/transfers")
    public ApiResponse<List<TransferResponse>> listOf(@PathVariable UUID employeeId) {
        return ApiResponse.ok(transferService.listOf(employeeId));
    }
}
