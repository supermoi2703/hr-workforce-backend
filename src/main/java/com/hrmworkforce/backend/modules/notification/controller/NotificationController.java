package com.hrmworkforce.backend.modules.notification.controller;

import com.hrmworkforce.backend.common.response.ApiResponse;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.notification.dto.NotificationDtos.NotificationResponse;
import com.hrmworkforce.backend.modules.notification.dto.NotificationDtos.UnreadCountResponse;
import com.hrmworkforce.backend.modules.notification.service.NotificationQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

/** Thông báo trong ứng dụng của người đang đăng nhập (chuông trên header). Ai cũng dùng được, chỉ thấy của mình. */
@Tag(name = "Notifications")
@RestController
@RequestMapping("/api/notifications")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class NotificationController {

    private final NotificationQueryService queryService;

    @Operation(summary = "My notifications, newest first")
    @GetMapping
    public ApiResponse<PageResponse<NotificationResponse>> mine(
            @RequestParam(defaultValue = "false") boolean unreadOnly,
            @ParameterObject @PageableDefault(size = 20) Pageable pageable) {
        return ApiResponse.ok(PageResponse.from(queryService.mine(unreadOnly, pageable)));
    }

    @Operation(summary = "Number of my unread notifications (bell badge)")
    @GetMapping("/unread-count")
    public ApiResponse<UnreadCountResponse> unreadCount() {
        return ApiResponse.ok(new UnreadCountResponse(queryService.unreadCount()));
    }

    @Operation(summary = "Mark one of my notifications as read (idempotent)")
    @PostMapping("/{id}/read")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markRead(@PathVariable UUID id) {
        queryService.markRead(id);
    }

    @Operation(summary = "Mark all my notifications as read")
    @PostMapping("/read-all")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markAllRead() {
        queryService.markAllRead();
    }
}
