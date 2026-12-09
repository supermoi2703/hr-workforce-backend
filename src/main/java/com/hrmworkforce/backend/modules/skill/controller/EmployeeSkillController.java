package com.hrmworkforce.backend.modules.skill.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.skill.dto.request.ConfirmSkillRequest;
import com.hrmworkforce.backend.modules.skill.dto.request.DeclareSkillRequest;
import com.hrmworkforce.backend.modules.skill.dto.request.VerifySkillRequest;
import com.hrmworkforce.backend.modules.skill.dto.response.EmployeeSkillResponse;
import com.hrmworkforce.backend.modules.skill.dto.response.PendingSkillResponse;
import com.hrmworkforce.backend.modules.skill.dto.response.SkillSearchResultResponse;
import com.hrmworkforce.backend.modules.skill.dto.response.SkillVerifierStatusResponse;
import com.hrmworkforce.backend.modules.skill.service.EmployeeSkillService;
import com.hrmworkforce.backend.modules.skill.service.SkillSearchService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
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

/**
 * Kỹ năng của nhân viên: tự khai ({@code /me}), quản lý xác nhận / sửa, hàng chờ xác nhận, tìm theo kỹ năng.
 */
@Tag(name = "Skills: employees")
@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
public class EmployeeSkillController {

    private final EmployeeSkillService employeeSkillService;
    private final SkillSearchService skillSearchService;

    // ===== Của mình =====

    @Operation(summary = "My skills, ordered by category then name")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/employees/me/skills")
    public ApiResponse<List<EmployeeSkillResponse>> mine() {
        return ApiResponse.ok(employeeSkillService.mine());
    }

    @Operation(summary = "Declare or update one of my skills",
            description = "Changing the level clears an earlier confirmation unless it equals the confirmed level; "
                    + "changing only years or note keeps it. New declarations need an active skill.")
    @PreAuthorize("isAuthenticated()")
    @PutMapping("/employees/me/skills/{skillId}")
    public ApiResponse<EmployeeSkillResponse> declare(@PathVariable UUID skillId,
                                                      @Valid @RequestBody DeclareSkillRequest request) {
        return ApiResponse.ok(employeeSkillService.declare(skillId, request));
    }

    @Operation(summary = "Remove one of my skills")
    @PreAuthorize("isAuthenticated()")
    @DeleteMapping("/employees/me/skills/{skillId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable UUID skillId) {
        employeeSkillService.remove(skillId);
    }

    // ===== Của người khác =====

    @Operation(summary = "Skills of an employee (self, skill:read, or someone who can verify them)")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/employees/{employeeId}/skills")
    public ApiResponse<List<EmployeeSkillResponse>> listOf(@PathVariable UUID employeeId) {
        return ApiResponse.ok(employeeSkillService.listOf(employeeId));
    }

    // Xác nhận theo sơ đồ tổ chức (ai có cấp dưới) cộng phạm vi skill:verify: service kiểm tra, không chặn ở đây.

    @Operation(summary = "Confirm the level the employee declared",
            description = "Anyone with subordinates on the org chart (every level), regardless of role; plus "
                    + "skill:verify scope (HR: office, HR_COMPANY / Admin: everyone). Never your own skills. "
                    + "Body is optional: {note}.")
    @PreAuthorize("isAuthenticated()")
    @PostMapping("/employees/{employeeId}/skills/{skillId}/confirm")
    public ApiResponse<EmployeeSkillResponse> confirm(@PathVariable UUID employeeId, @PathVariable UUID skillId,
                                                      @Valid @RequestBody(required = false)
                                                      ConfirmSkillRequest request) {
        return ApiResponse.ok(employeeSkillService.confirm(employeeId, skillId, request));
    }

    @Operation(summary = "Set the confirmed level of an employee's skill (adds the skill if not declared yet)",
            description = "Same scope as confirm. Does not change the employee's own level, years or note. "
                    + "A note is required when the level differs from the declared level "
                    + "(SKILL_CONFIRM_NOTE_REQUIRED).")
    @PreAuthorize("isAuthenticated()")
    @PutMapping("/employees/{employeeId}/skills/{skillId}")
    public ApiResponse<EmployeeSkillResponse> setLevel(@PathVariable UUID employeeId, @PathVariable UUID skillId,
                                                       @Valid @RequestBody VerifySkillRequest request) {
        return ApiResponse.ok(employeeSkillService.setLevel(employeeId, skillId, request));
    }

    @Operation(summary = "Whether I can verify anyone's skills (subordinates or skill:verify scope)")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/employee-skills/verifier-status")
    public ApiResponse<SkillVerifierStatusResponse> verifierStatus() {
        return ApiResponse.ok(employeeSkillService.verifierStatus());
    }

    @Operation(summary = "Skills waiting for my confirmation, oldest first (empty if I cannot verify anyone)")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/employee-skills/pending")
    public ApiResponse<PageResponse<PendingSkillResponse>> pending(
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return ApiResponse.ok(employeeSkillService.pending(pageable));
    }

    @Operation(summary = "Find working employees having every required skill and/or matching a name or code, ordered by name")
    @PreAuthorize("hasAuthority('" + PermissionCodes.SKILL_READ + "')")
    @GetMapping("/employee-skills/search")
    public ApiResponse<PageResponse<SkillSearchResultResponse>> search(
            @Parameter(description = "CODE or CODE:minLevel, repeatable (1-10), e.g. require=JAVA:3&require=SPRING_BOOT")
            @RequestParam(name = "require", required = false) List<String> requirements,
            @Parameter(description = "Name or employee code, at least 2 characters; without skills it finds people by name")
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) UUID officeId,
            @RequestParam(required = false) UUID departmentId,
            @RequestParam(required = false) UUID teamId,
            @Parameter(description = "true = only levels confirmed by a manager")
            @RequestParam(defaultValue = "false") boolean confirmedOnly,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return ApiResponse.ok(skillSearchService.search(requirements, keyword, officeId, departmentId, teamId,
                confirmedOnly, pageable));
    }
}
