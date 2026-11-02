package com.hrmworkforce.backend.modules.skill.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.skill.dto.request.SkillRequest;
import com.hrmworkforce.backend.modules.skill.dto.response.SkillResponse;
import com.hrmworkforce.backend.modules.skill.enums.SkillCategory;
import com.hrmworkforce.backend.modules.skill.service.SkillAdminService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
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

@Tag(name = "Skills: catalog")
@RestController
@RequestMapping("/api/skills")
@RequiredArgsConstructor
public class SkillController {

    private final SkillAdminService skillAdminService;

    @Operation(summary = "List skills in use, ordered by category then name "
            + "(includeInactive=true adds inactive ones; q searches code or name)")
    @PreAuthorize("isAuthenticated()")
    @GetMapping
    public ApiResponse<List<SkillResponse>> list(@RequestParam(defaultValue = "false") boolean includeInactive,
                                                 @RequestParam(required = false) SkillCategory category,
                                                 @RequestParam(required = false) String q) {
        return ApiResponse.ok(skillAdminService.list(includeInactive, category, q));
    }

    @Operation(summary = "Get a skill")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/{id}")
    public ApiResponse<SkillResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(skillAdminService.get(id));
    }

    @Operation(summary = "Add a skill to the catalog")
    @PreAuthorize("hasAuthority('" + PermissionCodes.SKILL_MANAGE + "')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<SkillResponse> create(@Valid @RequestBody SkillRequest request) {
        return ApiResponse.ok(skillAdminService.create(request));
    }

    @Operation(summary = "Replace a skill's code, name, category and description")
    @PreAuthorize("hasAuthority('" + PermissionCodes.SKILL_MANAGE + "')")
    @PutMapping("/{id}")
    public ApiResponse<SkillResponse> update(@PathVariable UUID id, @Valid @RequestBody SkillRequest request) {
        return ApiResponse.ok(skillAdminService.update(id, request));
    }

    @Operation(summary = "Stop using a skill: no new declarations, existing ones are kept (no-op if already inactive)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.SKILL_MANAGE + "')")
    @PostMapping("/{id}/deactivate")
    public ApiResponse<SkillResponse> deactivate(@PathVariable UUID id) {
        return ApiResponse.ok(skillAdminService.setActive(id, false));
    }

    @Operation(summary = "Use an inactive skill again (no-op if already active)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.SKILL_MANAGE + "')")
    @PostMapping("/{id}/activate")
    public ApiResponse<SkillResponse> activate(@PathVariable UUID id) {
        return ApiResponse.ok(skillAdminService.setActive(id, true));
    }
}
