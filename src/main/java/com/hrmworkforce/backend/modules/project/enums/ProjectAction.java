package com.hrmworkforce.backend.modules.project.enums;

/**
 * Hành động trên một dự án. Ai được làm gì: bảng duy nhất ở {@code ProjectPermissionTable}.
 */
public enum ProjectAction {
    /** Xem mô tả dự án, task và nội dung task. */
    VIEW_TASK_CONTENT,
    /** Xem % phân bổ của mọi người tham gia. */
    VIEW_ALLOCATION,
    /** Sửa tên, mô tả, thời gian. */
    EDIT_DETAILS,
    /** Đổi PM, phòng và văn phòng chủ quản, loại dự án, tính phí. */
    MANAGE_SETTINGS,
    /** Thêm, bớt người quan sát. */
    MANAGE_OBSERVERS,
    CLOSE,
    // Phần việc, sprint, giờ (đặc tả mục 3). Thêm người trực tiếp là tạm, tới khi có 3.4.
    MANAGE_MEMBERS,
    CREATE_TASK,
    EDIT_ANY_TASK,
    COMMENT,
    MANAGE_SPRINT,
    LOG_WORK
}
