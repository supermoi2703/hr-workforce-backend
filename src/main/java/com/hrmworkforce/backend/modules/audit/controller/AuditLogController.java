package com.hrmworkforce.backend.modules.audit.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.common.security.AuthenticatedUser;
import com.hrmworkforce.backend.modules.audit.dto.response.AuditLogResponse;
import com.hrmworkforce.backend.modules.audit.dto.response.MyActivityResponse;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.enums.AuditOutcome;
import com.hrmworkforce.backend.modules.audit.enums.AuditTargetType;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@Tag(name = "Audit log")
@RestController
@RequiredArgsConstructor
public class AuditLogController {

    private final AuditService auditService;

    @Operation(summary = "Search the audit log (newest first). from/to are ISO-8601 instants, e.g. 2026-10-01T00:00:00Z")
    @PreAuthorize("hasAuthority('" + PermissionCodes.AUDIT_READ + "')")
    @GetMapping("/api/audit-logs")
    public ApiResponse<PageResponse<AuditLogResponse>> search(
            @RequestParam(required = false) AuditAction action,
            @RequestParam(required = false) AuditOutcome outcome,
            @RequestParam(required = false) UUID actorId,
            @RequestParam(required = false) AuditTargetType targetType,
            @RequestParam(required = false) String targetId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to,
            @ParameterObject @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC)
            Pageable pageable) {
        AuditService.AuditSearchCriteria criteria =
                new AuditService.AuditSearchCriteria(action, outcome, actorId, targetType, targetId, from, to);
        return ApiResponse.ok(PageResponse.from(auditService.search(criteria, pageable)));
    }

    @Operation(summary = "My recent security activity: sign-ins, password changes, account status changes")
    @GetMapping("/api/auth/activity")
    public ApiResponse<PageResponse<MyActivityResponse>> myActivity(
            @AuthenticationPrincipal AuthenticatedUser currentUser,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(auditService.myActivity(currentUser.userId(), pageable)));
    }
}
