package com.hrmworkforce.backend.modules.dashboard.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.Block;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.BlocksResponse;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.HrDashboard;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.MyDashboard;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.ResourceDashboard;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.TeamDashboard;
import com.hrmworkforce.backend.modules.dashboard.service.HrDashboardService;
import com.hrmworkforce.backend.modules.dashboard.service.MyDashboardService;
import com.hrmworkforce.backend.modules.dashboard.service.ResourceDashboardService;
import com.hrmworkforce.backend.modules.dashboard.service.ResourceExcelExporter;
import com.hrmworkforce.backend.modules.dashboard.service.TeamDashboardService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

// Dashboard 3.6: chỉ đọc, số liệu theo phạm vi của người xem, tính bằng luật. Luật: README module dashboard.
@Tag(name = "Dashboard")
@RestController
@RequestMapping("/api/dashboard")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class DashboardController {

    static final MediaType XLSX =
            MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

    private final MyDashboardService myDashboardService;
    private final TeamDashboardService teamDashboardService;
    private final HrDashboardService hrDashboardService;
    private final ResourceDashboardService resourceDashboardService;
    private final ResourceExcelExporter excelExporter;

    @Operation(summary = "Blocks the current user can see on /dashboard: ME always; TEAM with subordinates on the org "
            + "chart; HR with employee:read scoped to an office or the company; RESOURCES when the allocation scope "
            + "covers someone besides themselves")
    @GetMapping("/blocks")
    public ApiResponse<BlocksResponse> blocks() {
        List<Block> blocks = new ArrayList<>(List.of(Block.ME));
        if (teamDashboardService.available()) {
            blocks.add(Block.TEAM);
        }
        if (hrDashboardService.available()) {
            blocks.add(Block.HR);
        }
        if (resourceDashboardService.available()) {
            blocks.add(Block.RESOURCES);
        }
        return ApiResponse.ok(new BlocksResponse(blocks));
    }

    @Operation(summary = "My block: pending requests, leave balance, projects today, today's attendance, payslip")
    @GetMapping("/me")
    public ApiResponse<MyDashboard> me() {
        return ApiResponse.ok(myDashboardService.dashboard());
    }

    @Operation(summary = "Team block: approvals waiting for me, who is away this week, planned utilization of the "
            + "team for 4 weeks. 403 without subordinates")
    @GetMapping("/team")
    public ApiResponse<TeamDashboard> team() {
        return ApiResponse.ok(teamDashboardService.dashboard());
    }

    @Operation(summary = "HR block: headcount, hires and terminations for 12 months, structure by department, "
            + "contracts ending in 60 days. 403 unless employee:read covers an office or the company")
    @GetMapping("/hr")
    public ApiResponse<HrDashboard> hr(@RequestParam(required = false) UUID officeId,
                                       @RequestParam(required = false) UUID departmentId) {
        return ApiResponse.ok(hrDashboardService.dashboard(officeId, departmentId));
    }

    @Operation(summary = "Resources block: planned and actual utilization, bench, billable, overload by rule. "
            + "Default range: 8 weeks from this Monday, at most 182 days")
    @GetMapping("/resources")
    public ApiResponse<ResourceDashboard> resources(
            @RequestParam(required = false) UUID officeId,
            @RequestParam(required = false) UUID departmentId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(resourceDashboardService.dashboard(officeId, departmentId, from, to));
    }

    @Operation(summary = "Resources block as an .xlsx file, one row per person, same scope and filters as the API")
    @GetMapping("/resources/export")
    public ResponseEntity<StreamingResponseBody> export(
            @RequestParam(required = false) UUID officeId,
            @RequestParam(required = false) UUID departmentId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        // Tính trước khi trả header: lỗi quyền / khoảng ngày vẫn ra JSON lỗi như mọi API.
        ResourceDashboardService.Snapshot snapshot = resourceDashboardService.snapshot(officeId, departmentId,
                from, to);
        String filename = "nguon-luc-" + snapshot.from() + "-" + snapshot.to() + ".xlsx";
        return ResponseEntity.ok()
                .contentType(XLSX)
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(filename).build().toString())
                .body(out -> excelExporter.write(snapshot, out));
    }
}
