package com.hrmworkforce.backend.modules.announcement.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.AnnouncementBoard;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.AnnouncementDetail;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.AnnouncementItem;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.CreateAnnouncementRequest;
import com.hrmworkforce.backend.modules.announcement.dto.AnnouncementDtos.UpdateAnnouncementRequest;
import com.hrmworkforce.backend.modules.announcement.enums.AnnouncementStatus;
import com.hrmworkforce.backend.modules.announcement.service.AnnouncementService;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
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

import java.util.UUID;

@Tag(name = "Announcements")
@RestController
@RequestMapping("/api/announcements")
@RequiredArgsConstructor
public class AnnouncementController {

    private final AnnouncementService announcementService;

    @Operation(summary = "Published announcements addressed to me: pinned first, then newest first")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ANNOUNCEMENT_READ + "')")
    @GetMapping
    public ApiResponse<PageResponse<AnnouncementItem>> list(
            @RequestParam(required = false) UUID categoryId,
            @RequestParam(required = false) String q,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(announcementService.list(categoryId, q, pageable)));
    }

    @Operation(summary = "Home of the board in one call: quick news plus a block per category in use. "
            + "perCategory is capped at 8 and quick at 20")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ANNOUNCEMENT_READ + "')")
    @GetMapping("/board")
    public ApiResponse<AnnouncementBoard> board(@RequestParam(defaultValue = "4") int perCategory,
                                                @RequestParam(defaultValue = "8") int quick) {
        return ApiResponse.ok(announcementService.board(perCategory, quick));
    }

    @Operation(summary = "A published announcement addressed to me; 404 otherwise")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ANNOUNCEMENT_READ + "')")
    @GetMapping("/{id}")
    public ApiResponse<AnnouncementDetail> get(@PathVariable UUID id) {
        return ApiResponse.ok(announcementService.get(id));
    }

    @Operation(summary = "Announcements in my management scope, every status, most recently changed first")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ANNOUNCEMENT_MANAGE + "')")
    @GetMapping("/manage")
    public ApiResponse<PageResponse<AnnouncementItem>> listManage(
            @RequestParam(required = false) AnnouncementStatus status,
            @RequestParam(required = false) String q,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(announcementService.listManage(status, q, pageable)));
    }

    @Operation(summary = "An announcement in my management scope, including drafts and removed ones")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ANNOUNCEMENT_MANAGE + "')")
    @GetMapping("/manage/{id}")
    public ApiResponse<AnnouncementDetail> getManage(@PathVariable UUID id) {
        return ApiResponse.ok(announcementService.getManage(id));
    }

    @Operation(summary = "Create a draft; HR may only target its own office")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ANNOUNCEMENT_MANAGE + "')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AnnouncementDetail> create(@Valid @RequestBody CreateAnnouncementRequest request) {
        return ApiResponse.ok(announcementService.create(request));
    }

    @Operation(summary = "Edit; the audience of a published announcement cannot change")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ANNOUNCEMENT_MANAGE + "')")
    @PutMapping("/{id}")
    public ApiResponse<AnnouncementDetail> update(@PathVariable UUID id,
                                                  @Valid @RequestBody UpdateAnnouncementRequest request) {
        return ApiResponse.ok(announcementService.update(id, request));
    }

    @Operation(summary = "Publish a draft; readers in the audience see it at once")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ANNOUNCEMENT_MANAGE + "')")
    @PostMapping("/{id}/publish")
    public ApiResponse<AnnouncementDetail> publish(@PathVariable UUID id) {
        return ApiResponse.ok(announcementService.publish(id));
    }

    @Operation(summary = "Remove a draft or published announcement (state change, not a delete)")
    @PreAuthorize("hasAuthority('" + PermissionCodes.ANNOUNCEMENT_MANAGE + "')")
    @PostMapping("/{id}/remove")
    public ApiResponse<AnnouncementDetail> remove(@PathVariable UUID id) {
        return ApiResponse.ok(announcementService.remove(id));
    }
}
