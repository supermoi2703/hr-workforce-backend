package com.hrmworkforce.backend.modules.organization.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgChartMemberResponse;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgChartOfficeResponse;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgChartResponse;
import com.hrmworkforce.backend.modules.organization.service.OrgChartService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Cây tổ chức cho màn hình /organization. Chỉ đọc. Mọi người đã đăng nhập đều xem được khung (phòng ban, team, trưởng
 * phòng); danh sách người và số người theo phạm vi người xem (OrgChartService, README mục 11).
 */
@Tag(name = "Organization: org chart")
@RestController
@RequestMapping("/api/org-chart")
@RequiredArgsConstructor
public class OrgChartController {

    private final OrgChartService orgChartService;

    @Operation(summary = "Departments with their teams: valid heads and headcounts of working employees; "
            + "executive board first, then by code. Units the caller cannot fully see are restricted: "
            + "headcounts and team lead are null")
    @PreAuthorize("isAuthenticated()")
    @GetMapping
    public ApiResponse<OrgChartResponse> tree(
            @Parameter(description = "Count only this office's employees and drop units with nobody from it "
                    + "(404 if the office does not exist)")
            @RequestParam(required = false) UUID officeId) {
        return ApiResponse.ok(orgChartService.tree(officeId));
    }

    @Operation(summary = "Offices in use with headcounts of working employees (null when the caller cannot see "
            + "everyone there), ordered by code")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/offices")
    public ApiResponse<List<OrgChartOfficeResponse>> offices() {
        return ApiResponse.ok(orgChartService.offices());
    }

    @Operation(summary = "Working employees of a chart node that the caller may see (employee:read scope, own "
            + "department, all department heads): filters are combined, department heads first, then team leads, "
            + "then by name (the sort parameter is ignored)")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/members")
    public ApiResponse<PageResponse<OrgChartMemberResponse>> members(
            @RequestParam(required = false) UUID officeId,
            @RequestParam(required = false) UUID departmentId,
            @RequestParam(required = false) UUID teamId,
            @Parameter(description = "true = members of departmentId outside its active teams; "
                    + "needs departmentId, not allowed with teamId")
            @RequestParam(defaultValue = "false") boolean withoutTeam,
            @Parameter(description = "Employee code or part of the full name, case-insensitive")
            @RequestParam(required = false) String keyword,
            @ParameterObject @PageableDefault(size = 50) Pageable pageable) {
        return ApiResponse.ok(orgChartService.members(officeId, departmentId, teamId, withoutTeam, keyword, pageable));
    }
}
