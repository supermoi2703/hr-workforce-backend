package com.hrmworkforce.backend.modules.announcement.enums;

/** DRAFT → PUBLISHED → REMOVED, hoặc DRAFT → REMOVED. Gỡ là đổi trạng thái, không xóa cứng. */
public enum AnnouncementStatus {
    DRAFT,
    PUBLISHED,
    REMOVED
}
