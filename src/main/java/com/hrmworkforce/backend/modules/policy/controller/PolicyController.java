package com.hrmworkforce.backend.modules.policy.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.policy.dto.PolicyDtos.AddPolicyValueRequest;
import com.hrmworkforce.backend.modules.policy.dto.PolicyDtos.PolicyDetailResponse;
import com.hrmworkforce.backend.modules.policy.dto.PolicyDtos.PolicySummaryResponse;
import com.hrmworkforce.backend.modules.policy.dto.PolicyDtos.PolicyValueResponse;
import com.hrmworkforce.backend.modules.policy.service.PolicyAdminService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(name = "Policies")
@RestController
@RequestMapping("/api/policies")
@RequiredArgsConstructor
public class PolicyController {

    private final PolicyAdminService policyAdminService;

    @Operation(summary = "List policy keys with the company-wide value in effect today")
    @PreAuthorize("hasAuthority('" + PermissionCodes.POLICY_READ + "')")
    @GetMapping
    public ApiResponse<List<PolicySummaryResponse>> list(@RequestParam(required = false) String ownerModule) {
        return ApiResponse.ok(policyAdminService.list(ownerModule));
    }

    @Operation(summary = "Policy definition with its full value history (newest first)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.POLICY_READ + "')")
    @GetMapping("/{key}")
    public ApiResponse<PolicyDetailResponse> detail(@PathVariable String key) {
        return ApiResponse.ok(policyAdminService.detail(key));
    }

    @Operation(summary = "Add a policy value effective from today or a future date (company-wide or per office)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.POLICY_MANAGE + "')")
    @PostMapping("/{key}/values")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<PolicyValueResponse> addValue(@PathVariable String key,
                                                     @Valid @RequestBody AddPolicyValueRequest request) {
        return ApiResponse.ok(policyAdminService.addValue(key, request.officeId(), request.value(),
                request.validFrom()));
    }

    @Operation(summary = "Delete a policy value that is not in effect yet")
    @PreAuthorize("hasAuthority('" + PermissionCodes.POLICY_MANAGE + "')")
    @DeleteMapping("/{key}/values/{valueId}")
    public ApiResponse<Void> deleteValue(@PathVariable String key, @PathVariable UUID valueId) {
        policyAdminService.deleteValue(key, valueId);
        return ApiResponse.ok(null);
    }
}
