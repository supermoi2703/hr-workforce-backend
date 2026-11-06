package com.hrmworkforce.backend.modules.project.enums;

/**
 * Vai trò trong dự án, suy ra từ {@code project_members} và có hiệu lực theo ngày. Không phải role hệ thống (C5).
 * Thứ tự khai báo là thứ tự ưu tiên khi một người có nhiều dòng.
 */
public enum ProjectRole {
    PM,
    /** Có phân bổ đã duyệt (3.4). */
    MEMBER,
    /** Theo dõi dự án, không làm việc trong dự án: không có % phân bổ, không log giờ. */
    OBSERVER
}
