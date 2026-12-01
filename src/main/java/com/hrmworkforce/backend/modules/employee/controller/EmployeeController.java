package com.hrmworkforce.backend.modules.employee.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.employee.dto.request.AvatarRequest;
import com.hrmworkforce.backend.modules.employee.dto.request.EmployeeRequest;
import com.hrmworkforce.backend.modules.employee.dto.request.EmployeeStatusRequest;
import com.hrmworkforce.backend.modules.employee.dto.request.MyProfileRequest;
import com.hrmworkforce.backend.modules.employee.dto.request.SensitiveInfoRequest;
import com.hrmworkforce.backend.modules.employee.dto.response.AvatarResponse;
import com.hrmworkforce.backend.modules.employee.dto.response.EmployeeDetailResponse;
import com.hrmworkforce.backend.modules.employee.dto.response.EmployeeHistoryItem;
import com.hrmworkforce.backend.modules.employee.dto.response.EmployeeListItem;
import com.hrmworkforce.backend.modules.employee.dto.response.EmployeeStatusResponse;
import com.hrmworkforce.backend.modules.employee.dto.response.SensitiveInfoResponse;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeHistoryGroup;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.service.EmployeeAdminService;
import com.hrmworkforce.backend.modules.employee.service.EmployeeAvatarService;
import com.hrmworkforce.backend.modules.employee.service.EmployeeHistoryService;
import com.hrmworkforce.backend.modules.employee.service.EmployeeSelfService;
import com.hrmworkforce.backend.modules.employee.service.EmployeeSensitiveService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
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

import java.util.UUID;

@Tag(name = "Employees")
@RestController
@RequestMapping("/api/employees")
@RequiredArgsConstructor
public class EmployeeController {

    private final EmployeeAdminService adminService;
    private final EmployeeSelfService selfService;
    private final EmployeeSensitiveService sensitiveService;
    private final EmployeeHistoryService historyService;
    private final EmployeeAvatarService avatarService;

    // ===== Hồ sơ của tôi =====

    @Operation(summary = "My employee profile")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/me")
    public ApiResponse<EmployeeDetailResponse> me() {
        return ApiResponse.ok(selfService.me());
    }

    @Operation(summary = "Update my personal details (phone, personal email, date of birth, gender, address)")
    @PreAuthorize("isAuthenticated()")
    @PutMapping("/me")
    public ApiResponse<EmployeeDetailResponse> updateMe(@Valid @RequestBody MyProfileRequest request) {
        return ApiResponse.ok(selfService.updateMe(request));
    }

    @Operation(summary = "My sensitive details (read only; HR updates them)")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/me/sensitive")
    public ApiResponse<SensitiveInfoResponse> mySensitive() {
        return ApiResponse.ok(sensitiveService.mine());
    }

    @Operation(summary = "My profile photo as a short-lived link; null when there is none")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/me/avatar")
    public ApiResponse<AvatarResponse> myAvatar() {
        return ApiResponse.ok(new AvatarResponse(avatarService.mine()));
    }

    @Operation(summary = "Use an uploaded AVATAR file as my profile photo")
    @PreAuthorize("isAuthenticated()")
    @PutMapping("/me/avatar")
    public ApiResponse<AvatarResponse> changeMyAvatar(@Valid @RequestBody AvatarRequest request) {
        return ApiResponse.ok(new AvatarResponse(avatarService.change(request.fileId())));
    }

    @Operation(summary = "Remove my profile photo")
    @PreAuthorize("isAuthenticated()")
    @DeleteMapping("/me/avatar")
    public ApiResponse<AvatarResponse> removeMyAvatar() {
        avatarService.remove();
        return ApiResponse.ok(new AvatarResponse(null));
    }

    // ===== HR / Manager (trong phạm vi dữ liệu) =====

    @Operation(summary = "Search employees within the caller's data scope (no personal details)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.EMPLOYEE_READ + "')")
    @GetMapping
    public ApiResponse<PageResponse<EmployeeListItem>> list(
            @RequestParam(required = false) UUID officeId,
            @RequestParam(required = false) UUID departmentId,
            @RequestParam(required = false) UUID teamId,
            @RequestParam(required = false) EmployeeStatus status,
            @RequestParam(required = false) String keyword,
            @ParameterObject @PageableDefault(size = 20, sort = "employeeCode", direction = Sort.Direction.ASC)
            Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(adminService.list(
                new EmployeeSearchCriteria(officeId, departmentId, teamId, status, keyword), pageable)));
    }

    @Operation(summary = "Employee profile; personal details only for HR in scope and the employee themself")
    @PreAuthorize("hasAuthority('" + PermissionCodes.EMPLOYEE_READ + "')")
    @GetMapping("/{id}")
    public ApiResponse<EmployeeDetailResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(adminService.get(id));
    }

    @Operation(summary = "Create an employee profile (ONBOARDING); office HR only in their own office")
    @PreAuthorize("hasAuthority('" + PermissionCodes.EMPLOYEE_MANAGE + "')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<EmployeeDetailResponse> create(@Valid @RequestBody EmployeeRequest request) {
        return ApiResponse.ok(adminService.create(request));
    }

    @Operation(summary = "Replace an employee profile (version required); status changes go through /status")
    @PreAuthorize("hasAuthority('" + PermissionCodes.EMPLOYEE_MANAGE + "')")
    @PutMapping("/{id}")
    public ApiResponse<EmployeeDetailResponse> update(@PathVariable UUID id,
                                                      @Valid @RequestBody EmployeeRequest request) {
        return ApiResponse.ok(adminService.update(id, request));
    }

    @Operation(summary = "Change employment status; TERMINATED locks the account, ON_LEAVE reassigns pending approvals")
    @PreAuthorize("hasAuthority('" + PermissionCodes.EMPLOYEE_MANAGE + "')")
    @PostMapping("/{id}/status")
    public ApiResponse<EmployeeStatusResponse> changeStatus(@PathVariable UUID id,
                                                            @Valid @RequestBody EmployeeStatusRequest request) {
        return ApiResponse.ok(adminService.changeStatus(id, request));
    }

    @Operation(summary = "Change history of an employee, newest first; groups needing another permission are left out")
    @PreAuthorize("hasAuthority('" + PermissionCodes.EMPLOYEE_MANAGE + "')")
    @GetMapping("/{id}/history")
    public ApiResponse<PageResponse<EmployeeHistoryItem>> history(
            @PathVariable UUID id,
            @RequestParam(required = false) EmployeeHistoryGroup group,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(historyService.list(id, group, pageable)));
    }

    @Operation(summary = "Sensitive details of an employee (national id, tax code, social insurance, bank, dependents)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.EMPLOYEE_SENSITIVE + "')")
    @GetMapping("/{id}/sensitive")
    public ApiResponse<SensitiveInfoResponse> sensitive(@PathVariable UUID id) {
        return ApiResponse.ok(sensitiveService.get(id));
    }

    @Operation(summary = "Replace sensitive details of an employee (version required once saved)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.EMPLOYEE_SENSITIVE + "')")
    @PutMapping("/{id}/sensitive")
    public ApiResponse<SensitiveInfoResponse> updateSensitive(@PathVariable UUID id,
                                                              @Valid @RequestBody SensitiveInfoRequest request) {
        return ApiResponse.ok(sensitiveService.update(id, request));
    }
}
