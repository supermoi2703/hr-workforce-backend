package com.hrmworkforce.backend.modules.project.realtime;

import com.hrmworkforce.backend.modules.notification.realtime.StompSubscriptionGuard;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.service.ProjectAccessService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.UUID;

/*
 Cho subscribe /topic/projects/{id}/board đúng người mà REST GET /api/projects/{id}/board cho xem: quyền
 VIEW_TASK_CONTENT của ProjectAccessService (thành viên, PM, quản lý... theo ProjectPermissionTable).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ProjectBoardSubscriptionGuard implements StompSubscriptionGuard {

    private final ProjectAccessService accessService;

    @Override
    public boolean supports(String destination) {
        return destination.startsWith(ProjectBoardPushListener.DESTINATION_PREFIX)
                && destination.endsWith(ProjectBoardPushListener.DESTINATION_SUFFIX);
    }

    @Override
    public boolean allowed(Authentication user, String destination) {
        UUID projectId = parseProjectId(destination);
        if (projectId == null) {
            return false;
        }
        // ProjectAccessService đọc người dùng từ SecurityContext, mà luồng STOMP không có: đặt tạm rồi trả lại
        SecurityContext previous = SecurityContextHolder.getContext();
        try {
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(user);
            SecurityContextHolder.setContext(context);
            return accessService.can(projectId, ProjectAction.VIEW_TASK_CONTENT);
        } catch (RuntimeException e) {
            log.warn("Board subscription check failed for {}", destination, e);
            return false;
        } finally {
            SecurityContextHolder.setContext(previous);
        }
    }

    // UUID sai định dạng → null, để từ chối thay vì ném lỗi
    private UUID parseProjectId(String destination) {
        if (destination.length() < ProjectBoardPushListener.DESTINATION_PREFIX.length()
                + ProjectBoardPushListener.DESTINATION_SUFFIX.length()) {
            return null;
        }
        String raw = destination.substring(ProjectBoardPushListener.DESTINATION_PREFIX.length(),
                destination.length() - ProjectBoardPushListener.DESTINATION_SUFFIX.length());
        try {
            UUID id = UUID.fromString(raw);
            return id.toString().equalsIgnoreCase(raw) ? id : null; // fromString nhận cả chuỗi ngắn bất thường
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
