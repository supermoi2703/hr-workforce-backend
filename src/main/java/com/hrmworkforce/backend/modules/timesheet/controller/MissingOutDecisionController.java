package com.hrmworkforce.backend.modules.timesheet.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.BatchDecisionRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.BatchItemResult;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionRequest;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.DecisionResponse;
import com.hrmworkforce.backend.modules.timesheet.dto.MissingOutDecisionDtos.PendingDecisionDay;
import com.hrmworkforce.backend.modules.timesheet.service.MissingOutDecisionService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

@Tag(name = "Timesheet decisions")
@RestController
@RequestMapping("/api/timesheet-days")
@RequiredArgsConstructor
public class MissingOutDecisionController {

    private final MissingOutDecisionService decisionService;

    @Operation(summary = "Missing check-out days still waiting for an HR decision, within the data scope")
    @GetMapping("/pending-decisions")
    @PreAuthorize("hasAuthority('attendance:manage')")
    public ApiResponse<List<PendingDecisionDay>> pending(
            @Parameter(description = "Optional office filter") @RequestParam(required = false) UUID officeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(decisionService.pending(officeId, from, to));
    }

    @Operation(summary = "Decide FULL / HALF / ZERO for one missing check-out day (or change the decision, "
            + "sending currentDecisionId). 403 on your own day, 409 if someone decided first")
    @PostMapping("/decisions")
    @PreAuthorize("hasAuthority('attendance:manage')")
    public ApiResponse<DecisionResponse> decide(@Valid @RequestBody DecisionRequest request) {
        return ApiResponse.ok(decisionService.decide(request));
    }

    @Operation(summary = "Decide many days at once; every day is independent and reports its own success or error")
    @PostMapping("/decisions/batch")
    @PreAuthorize("hasAuthority('attendance:manage')")
    public ApiResponse<List<BatchItemResult>> decideBatch(@Valid @RequestBody BatchDecisionRequest request) {
        return ApiResponse.ok(decisionService.decideBatch(request.items()));
    }
}
