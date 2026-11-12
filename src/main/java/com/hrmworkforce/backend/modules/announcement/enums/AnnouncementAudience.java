package com.hrmworkforce.backend.modules.announcement.enums;

/**
 * Đối tượng nhận. DEPARTMENT là mọi người của phòng ban ở mọi văn phòng (phòng ban không thuộc văn phòng nào), nên
 * HR văn phòng không nhắm được loại này.
 */
public enum AnnouncementAudience {
    COMPANY,
    OFFICE,
    DEPARTMENT
}
