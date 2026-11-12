package com.hrmworkforce.backend.modules.announcement.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.CategoryDetail;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.CreateCategoryRequest;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.UpdateCategoryRequest;
import com.hrmworkforce.backend.modules.announcement.service.AnnouncementCategoryService;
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
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@Tag(name = "Announcement categories")
@RestController
@RequestMapping("/api/announcement-categories")
@RequiredArgsConstructor
public class AnnouncementCategoryController {

    private final AnnouncementCategoryService categoryService;

    @Operation(summary = "Categories in use, in display order: for the filter and the post form")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ANNOUNCEMENT_READ + "')")
    @GetMapping
    public ApiResponse<List<CategoryDetail>> listActive() {
        return ApiResponse.ok(categoryService.listActive());
    }

    @Operation(summary = "Every category, including the ones no longer in use")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ANNOUNCEMENT_MANAGE + "')")
    @GetMapping("/all")
    public ApiResponse<List<CategoryDetail>> listAll() {
        return ApiResponse.ok(categoryService.listAll());
    }

    @Operation(summary = "Create a category; company-wide HR and admins only")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ANNOUNCEMENT_MANAGE + "')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<CategoryDetail> create(@Valid @RequestBody CreateCategoryRequest request) {
        return ApiResponse.ok(categoryService.create(request));
    }

    @Operation(summary = "Edit name, colour and order; company-wide HR and admins only")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ANNOUNCEMENT_MANAGE + "')")
    @PutMapping("/{id}")
    public ApiResponse<CategoryDetail> update(@PathVariable UUID id, @Valid @RequestBody UpdateCategoryRequest request) {
        return ApiResponse.ok(categoryService.update(id, request));
    }

    @Operation(summary = "Stop using a category: old posts keep it, new posts cannot pick it")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ANNOUNCEMENT_MANAGE + "')")
    @PostMapping("/{id}/deactivate")
    public ApiResponse<CategoryDetail> deactivate(@PathVariable UUID id) {
        return ApiResponse.ok(categoryService.setActive(id, false));
    }

    @Operation(summary = "Use a category again")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ANNOUNCEMENT_MANAGE + "')")
    @PostMapping("/{id}/activate")
    public ApiResponse<CategoryDetail> activate(@PathVariable UUID id) {
        return ApiResponse.ok(categoryService.setActive(id, true));
    }
}
