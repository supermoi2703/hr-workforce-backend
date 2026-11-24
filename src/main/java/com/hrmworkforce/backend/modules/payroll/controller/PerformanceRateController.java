package com.hrmworkforce.backend.modules.payroll.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.payroll.dto.PerformanceRateDtos.CreateRequest;
import com.hrmworkforce.backend.modules.payroll.dto.PerformanceRateDtos.RateView;
import com.hrmworkforce.backend.modules.payroll.service.PerformanceRateService;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(name = "Payroll performance rates")
@RestController
@RequestMapping("/api/payroll/performance-rates")
@PreAuthorize("hasAuthority('payroll:config')")
@RequiredArgsConstructor
public class PerformanceRateController {

    private final PerformanceRateService service;

    @Operation(summary = "List current, historical and scheduled performance rates. Active marks the latest rate "
            + "effective today for each level and optional position. 403 without payroll:config.")
    @GetMapping
    public ApiResponse<List<RateView>> list() {
        return ApiResponse.ok(service.list());
    }

    @Operation(summary = "Create a performance rate in whole VND. Null position applies to the whole level. "
            + "201 created, 400 invalid data, 403 without payroll:config, 409 RATE_ALREADY_EXISTS.")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<RateView> create(@Valid @RequestBody CreateRequest request) {
        return ApiResponse.ok(service.create(request));
    }

    @Operation(summary = "Delete a rate scheduled after today. 403 without payroll:config, 404 RATE_NOT_FOUND, "
            + "409 RATE_IN_USE for rates effective today or earlier.")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable UUID id) {
        service.delete(id);
        return ApiResponse.ok(null);
    }
}
