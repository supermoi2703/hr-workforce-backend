package com.hrmworkforce.backend.modules.project.service;

/**
 * Tư cách của người đang đăng nhập đối với một dự án. Một người có thể có nhiều tư cách cùng lúc.
 */
enum ProjectActor {
    PM,
    MEMBER,
    OBSERVER,
    /** Trưởng phòng hợp lệ của phòng chủ quản. */
    OWNER_HEAD,
    /** Trưởng Ban Giám đốc. */
    DIRECTOR,
    /** Có {@code project:manage}: gỡ rối, không phải luồng hằng ngày. */
    ADMIN,
    /** Có {@code allocation:read} (HR): chỉ xem % phân bổ. */
    ALLOCATION_READER
}
