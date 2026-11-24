package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.AllocationPeopleResponse;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.AllocationRequestResponse;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.AvailabilityResponse;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.EndAllocationRequest;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.PersonAllocationsResponse;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.ProposeAllocationRequest;
import com.hrmworkforce.backend.modules.project.dto.AllocationDtos.TeamLoadResponse;
import com.hrmworkforce.backend.modules.project.enums.AllocationRequestStatus;
import com.hrmworkforce.backend.modules.project.service.AllocationPeopleService;
import com.hrmworkforce.backend.modules.project.service.AllocationRequestService;
import com.hrmworkforce.backend.modules.project.service.AllocationTeamService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

// Đề xuất phân bổ có duyệt (3.4). Duyệt, từ chối, rút ở /api/approvals (loại ALLOCATION). Luật: README module mục 8.
@Tag(name = "Allocations")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
@PreAuthorize("hasAuthority('" + PermissionCodes.PROJECT_READ + "')")
public class AllocationController {

    private final AllocationRequestService allocationService;
    private final AllocationTeamService teamService;
    private final AllocationPeopleService peopleService;

    @Operation(summary = "Propose one or more people to join the project for a period; each person gets an approval "
            + "request for their department head and the PM. No percent any more: load comes from task hours "
            + "(a percent in the body is ignored)")
    @PostMapping("/projects/{id}/allocation-requests")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<List<AllocationRequestResponse>> propose(@PathVariable UUID id,
                                                                @Valid @RequestBody ProposeAllocationRequest body) {
        return ApiResponse.ok(allocationService.propose(id, body));
    }

    @Operation(summary = "Allocation requests of a project, newest first. Needs the right to see the project's allocations")
    @GetMapping("/projects/{id}/allocation-requests")
    public ApiResponse<List<AllocationRequestResponse>> requests(
            @PathVariable UUID id, @RequestParam(required = false) AllocationRequestStatus status) {
        return ApiResponse.ok(allocationService.listForProject(id, status));
    }

    @Operation(summary = "A person's load in a period, computed from task hours (zone, peak week, weeks), before "
            + "proposing them for this project. Without to: 4 weeks")
    @GetMapping("/projects/{id}/allocation-availability")
    public ApiResponse<AvailabilityResponse> availability(
            @PathVariable UUID id,
            @RequestParam UUID employeeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(allocationService.availability(id, employeeId, from, to));
    }

    @Operation(summary = "End a member's allocation early, without approval. No lastDay: leaves now and their open "
            + "tasks become unassigned")
    @PostMapping("/projects/{id}/members/{employeeId}/end")
    public ApiResponse<Void> end(@PathVariable UUID id, @PathVariable UUID employeeId,
                                 @RequestBody(required = false) EndAllocationRequest body) {
        allocationService.end(id, employeeId, body == null ? null : body.lastDay());
        return ApiResponse.ok(null);
    }

    @Operation(summary = "Allocation schedule of one person across projects, approved and pending, with totals per "
            + "period. For the person, their managers, the director, allocation readers within their data scope and "
            + "project admins. Default: next 180 days")
    @GetMapping("/allocations")
    public ApiResponse<PersonAllocationsResponse> schedule(
            @RequestParam UUID employeeId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(allocationService.personSchedule(employeeId, from, to));
    }

    @Operation(summary = "People whose allocation schedule the caller can open, for the person picker. reach SELF: "
            + "nobody else; SCOPED: a bounded list (subordinates, own office for office HR), filtered by keyword when "
            + "given; ALL: company-wide search, keyword of at least 2 characters")
    @GetMapping("/allocations/people")
    public ApiResponse<AllocationPeopleResponse> people(@RequestParam(required = false) String keyword) {
        return ApiResponse.ok(peopleService.search(keyword));
    }

    @Operation(summary = "Weekly load of the people the caller can see (same rule as /allocations), filtered by office, "
            + "department, team or name; heaviest first, at most 100 rows. Default 10 weeks from last Monday, at most "
            + "26 weeks; more than 300 people asks for a narrower filter")
    @GetMapping("/allocations/team")
    public ApiResponse<TeamLoadResponse> team(
            @RequestParam(required = false) UUID officeId,
            @RequestParam(required = false) UUID departmentId,
            @RequestParam(required = false) UUID teamId,
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return ApiResponse.ok(teamService.team(officeId, departmentId, teamId, keyword, from, to));
    }
}
