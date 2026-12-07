package com.hrmworkforce.backend.modules.project.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.WorkCategoryRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.WorkCategoryResponse;
import com.hrmworkforce.backend.modules.project.service.WorkCategoryService;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(name = "Projects: work categories")
@RestController
@RequestMapping("/api/work-categories")
@RequiredArgsConstructor
public class WorkCategoryController {

    private final WorkCategoryService workCategoryService;

    @Operation(summary = "List work categories in display order with default hours and suggested skills "
            + "(includeInactive=true adds inactive ones)")
    @PreAuthorize("isAuthenticated()")
    @GetMapping
    public ApiResponse<List<WorkCategoryResponse>> list(@RequestParam(defaultValue = "false") boolean includeInactive) {
        return ApiResponse.ok(workCategoryService.list(includeInactive));
    }

    @Operation(summary = "Get a work category")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/{id}")
    public ApiResponse<WorkCategoryResponse> get(@PathVariable UUID id) {
        return ApiResponse.ok(workCategoryService.get(id));
    }

    @Operation(summary = "Add a work category (admin, manager)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.WORK_CATEGORY_MANAGE + "')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<WorkCategoryResponse> create(@Valid @RequestBody WorkCategoryRequest request) {
        return ApiResponse.ok(workCategoryService.create(request));
    }

    @Operation(summary = "Replace a work category's code, name, phase, default hours, order and skills (admin, manager). "
            + "Existing tasks keep their own hours and skills")
    @PreAuthorize("hasAuthority('" + PermissionCodes.WORK_CATEGORY_MANAGE + "')")
    @PutMapping("/{id}")
    public ApiResponse<WorkCategoryResponse> update(@PathVariable UUID id,
                                                    @Valid @RequestBody WorkCategoryRequest request) {
        return ApiResponse.ok(workCategoryService.update(id, request));
    }

    @Operation(summary = "Stop offering a work category for new tasks; tasks using it keep it (admin, manager)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.WORK_CATEGORY_MANAGE + "')")
    @PostMapping("/{id}/deactivate")
    public ApiResponse<WorkCategoryResponse> deactivate(@PathVariable UUID id) {
        return ApiResponse.ok(workCategoryService.setActive(id, false));
    }

    @Operation(summary = "Delete a work category no task uses, e.g. one created by mistake; one in use must be "
            + "deactivated instead (admin, manager)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.WORK_CATEGORY_MANAGE + "')")
    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable UUID id) {
        workCategoryService.delete(id);
        return ApiResponse.ok(null);
    }

    @Operation(summary = "Offer an inactive work category again (admin, manager)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.WORK_CATEGORY_MANAGE + "')")
    @PostMapping("/{id}/activate")
    public ApiResponse<WorkCategoryResponse> activate(@PathVariable UUID id) {
        return ApiResponse.ok(workCategoryService.setActive(id, true));
    }
}
