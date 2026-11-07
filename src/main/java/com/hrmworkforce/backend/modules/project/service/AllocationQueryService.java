package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.project.dto.AllocationView;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * Service public về phân bổ đã có hiệu lực, cho 3.4 (kiểm tra 100%), dashboard 3.6, AI-3. Gồm PM và thành viên của dự án
 * còn chạy; người quan sát không tính. Đề xuất đang chờ duyệt thêm ở 3.4.
 */
public interface AllocationQueryService {

    /** Các khoảng phân bổ giao với [from, to], sắp theo ngày bắt đầu. */
    List<AllocationView> allocationsOf(UUID employeeId, LocalDate from, LocalDate to);

    /** Tổng % phân bổ trong ngày {@code day}; có thể vượt 100 cho tới khi 3.4 kiểm tra giới hạn. */
    int allocatedPercentOn(UUID employeeId, LocalDate day);
}
