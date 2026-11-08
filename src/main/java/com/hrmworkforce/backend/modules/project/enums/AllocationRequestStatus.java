package com.hrmworkforce.backend.modules.project.enums;

/**
 * Trạng thái đề xuất phân bổ. Đi theo yêu cầu duyệt loại {@code ALLOCATION} của bộ máy approval.
 */
public enum AllocationRequestStatus {
    PENDING,
    /** Đã áp vào {@code project_members}. */
    APPROVED,
    REJECTED,
    /** Người tạo rút, hoặc hệ thống rút khi dự án đóng, đổi PM, người được đề xuất nghỉ việc. */
    WITHDRAWN
}
