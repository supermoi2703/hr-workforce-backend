package com.hrmworkforce.backend.modules.project.dto.response;

/**
 * Người đang đăng nhập được làm gì trên dự án. Frontend hiện nút theo đây, không tự suy quyền.
 */
public record ProjectPermissionsResponse(
        boolean editDetails,
        boolean manageSettings,
        boolean manageObservers,
        boolean close,
        boolean viewTaskContent,
        boolean viewAllocation,
        boolean manageMembers,
        boolean createTask,
        boolean editAnyTask,
        boolean manageSprint,
        boolean logWork
) {
}
