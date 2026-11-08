package com.hrmworkforce.backend.modules.project.event;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Phân bổ của một người ở một dự án vừa đổi: đề xuất được duyệt, hoặc kết thúc sớm. Dành cho thông báo 1.7 (báo nhân
 * viên, PM) và dashboard 3.6. Phát trong transaction của thao tác gốc.
 *
 * @param from    ngày đầu của phần thay đổi
 * @param to      ngày cuối; null = không có ngày kết thúc
 * @param percent % mới trong [from, to]; 0 khi kết thúc sớm
 */
public record AllocationChangedEvent(
        UUID projectId,
        String projectCode,
        UUID employeeId,
        LocalDate from,
        LocalDate to,
        int percent
) {
}
