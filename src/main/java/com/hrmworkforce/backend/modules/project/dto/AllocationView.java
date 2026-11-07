package com.hrmworkforce.backend.modules.project.dto;

import com.hrmworkforce.backend.modules.project.enums.ProjectRole;

import java.time.LocalDate;
import java.util.UUID;

/**
 * Một khoảng phân bổ của một nhân viên trên một dự án còn chạy, cho {@code AllocationQueryService}.
 *
 * @param role    PM hoặc MEMBER
 * @param percent % thời gian dành cho dự án
 * @param toDate  ngày cuối cùng; null = chưa có ngày kết thúc
 */
public record AllocationView(
        UUID projectId,
        String projectCode,
        UUID employeeId,
        ProjectRole role,
        int percent,
        LocalDate fromDate,
        LocalDate toDate
) {
}
