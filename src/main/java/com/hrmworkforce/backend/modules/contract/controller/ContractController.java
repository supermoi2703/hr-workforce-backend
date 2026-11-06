package com.hrmworkforce.backend.modules.contract.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.ContractDetail;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.ContractListItem;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.CreateContractRequest;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.EndContractRequest;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.SalaryRequest;
import com.hrmworkforce.backend.modules.contract.dto.ContractDtos.UpdateContractRequest;
import com.hrmworkforce.backend.modules.contract.enums.ContractState;
import com.hrmworkforce.backend.modules.contract.enums.ContractType;
import com.hrmworkforce.backend.modules.contract.service.ContractAdminService;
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

import java.util.List;
import java.util.UUID;

@Tag(name = "Contracts")
@RestController
@RequestMapping("/api/contracts")
@RequiredArgsConstructor
public class ContractController {

    private final ContractAdminService contractService;

    @Operation(summary = "My contracts and salary history")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/me")
    public ApiResponse<List<ContractDetail>> mine() {
        return ApiResponse.ok(contractService.mine());
    }

    @Operation(summary = "Search contracts within the caller's data scope (no salary amounts)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.CONTRACT_READ + "')")
    @GetMapping
    public ApiResponse<PageResponse<ContractListItem>> list(
            @RequestParam(required = false) UUID employeeId,
            @RequestParam(required = false) UUID officeId,
            @RequestParam(required = false) ContractType type,
            @RequestParam(required = false) ContractState state,
            @RequestParam(required = false) String keyword,
            @ParameterObject @PageableDefault(size = 20, sort = "startDate", direction = Sort.Direction.DESC)
            Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(contractService.list(employeeId, officeId, type, state, keyword, pageable)));
    }

    @Operation(summary = "Contracts ending soon with no follow-up contract (days defaults to the policy value)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.CONTRACT_READ + "')")
    @GetMapping("/expiring")
    public ApiResponse<List<ContractListItem>> expiring(@RequestParam(required = false) Integer days) {
        return ApiResponse.ok(contractService.expiring(days));
    }

    @Operation(summary = "Contract with its full salary history")
    @PreAuthorize("hasAuthority('" + PermissionCodes.CONTRACT_READ + "')")
    @GetMapping("/{id}")
    public ApiResponse<ContractDetail> get(@PathVariable UUID id) {
        return ApiResponse.ok(contractService.get(id));
    }

    @Operation(summary = "Create a contract with its first salary")
    @PreAuthorize("hasAuthority('" + PermissionCodes.CONTRACT_MANAGE + "')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ContractDetail> create(@Valid @RequestBody CreateContractRequest request) {
        return ApiResponse.ok(contractService.create(request));
    }

    @Operation(summary = "Replace a contract that has not started (version required)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.CONTRACT_MANAGE + "')")
    @PutMapping("/{id}")
    public ApiResponse<ContractDetail> update(@PathVariable UUID id,
                                              @Valid @RequestBody UpdateContractRequest request) {
        return ApiResponse.ok(contractService.update(id, request));
    }

    @Operation(summary = "Delete a contract that has not started")
    @PreAuthorize("hasAuthority('" + PermissionCodes.CONTRACT_MANAGE + "')")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable UUID id) {
        contractService.delete(id);
    }

    @Operation(summary = "End a contract early (version required)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.CONTRACT_MANAGE + "')")
    @PostMapping("/{id}/end")
    public ApiResponse<ContractDetail> end(@PathVariable UUID id, @Valid @RequestBody EndContractRequest request) {
        return ApiResponse.ok(contractService.end(id, request));
    }

    @Operation(summary = "Add a salary change; a reason is required when it is effective today or earlier")
    @PreAuthorize("hasAuthority('" + PermissionCodes.CONTRACT_MANAGE + "')")
    @PostMapping("/{id}/salaries")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<ContractDetail> addSalary(@PathVariable UUID id, @Valid @RequestBody SalaryRequest request) {
        return ApiResponse.ok(contractService.addSalary(id, request));
    }

    @Operation(summary = "Change a future salary (not the first one of the contract)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.CONTRACT_MANAGE + "')")
    @PutMapping("/{id}/salaries/{salaryId}")
    public ApiResponse<ContractDetail> updateSalary(@PathVariable UUID id, @PathVariable UUID salaryId,
                                                    @Valid @RequestBody SalaryRequest request) {
        return ApiResponse.ok(contractService.updateSalary(id, salaryId, request));
    }

    @Operation(summary = "Delete a future salary (not the first one of the contract)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.CONTRACT_MANAGE + "')")
    @DeleteMapping("/{id}/salaries/{salaryId}")
    public ApiResponse<ContractDetail> deleteSalary(@PathVariable UUID id, @PathVariable UUID salaryId) {
        return ApiResponse.ok(contractService.deleteSalary(id, salaryId));
    }
}
