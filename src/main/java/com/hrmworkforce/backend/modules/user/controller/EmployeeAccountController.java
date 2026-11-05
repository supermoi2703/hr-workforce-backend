package com.hrmworkforce.backend.modules.user.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import com.hrmworkforce.backend.modules.user.dto.request.EmployeeAccountRequest;
import com.hrmworkforce.backend.modules.user.dto.response.UserDetailResponse;
import com.hrmworkforce.backend.modules.user.service.EmployeeAccountService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Đặt ở module user (tạo tài khoản) dù đường dẫn nằm dưới /api/employees: module employee không phụ thuộc user. */
@Tag(name = "Employees")
@RestController
@RequiredArgsConstructor
public class EmployeeAccountController {

    private final EmployeeAccountService employeeAccountService;

    @Operation(summary = "Create the login account of an employee (work email, activation code emailed), "
            + "or link an existing unlinked account with the same email")
    @PreAuthorize("hasAuthority('" + PermissionCodes.USER_CREATE + "')")
    @PostMapping("/api/employees/{id}/account")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<UserDetailResponse> provision(@AuthenticationPrincipal AuthenticatedUser actor,
                                                     @PathVariable UUID id,
                                                     @Valid @RequestBody(required = false) EmployeeAccountRequest request) {
        return ApiResponse.ok(employeeAccountService.provision(actor, id, request));
    }
}
