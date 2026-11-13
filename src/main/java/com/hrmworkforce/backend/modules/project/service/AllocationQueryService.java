package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.project.dto.AllocationView;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Service public về phân bổ đã có hiệu lực, cho 3.4 (kiểm tra 100%), dashboard 3.6, AI-3. Gồm PM và thành viên của dự án
 * còn chạy; người quan sát không tính. Đề xuất đang chờ duyệt không tính.
 * <p>
 * Tính giống trần phân bổ (README mục 8.3): dự án đã đóng không tính; dòng không có ngày kết thúc (thường là dòng PM) chỉ
 * tính tới ngày kết thúc dự kiến của dự án, nên {@link AllocationView#toDate()} là ngày cuối được tính, không phải ngày
 * kết thúc ghi trên dòng. Không lọc theo người đang đăng nhập: module gọi tự áp phạm vi xem ({@link AllocationScopeQuery}).
 */
public interface AllocationQueryService {

    /** Các khoảng phân bổ giao với [from, to], sắp theo ngày bắt đầu. */
    List<AllocationView> allocationsOf(UUID employeeId, LocalDate from, LocalDate to);

    /** Như {@link #allocationsOf(UUID, LocalDate, LocalDate)} cho nhiều người, đọc một lần; sắp theo người rồi ngày. */
    List<AllocationView> allocationsOf(Collection<UUID> employeeIds, LocalDate from, LocalDate to);

    /** Tổng % phân bổ trong ngày {@code day}. */
    int allocatedPercentOn(UUID employeeId, LocalDate day);

    /** Trần tổng % của một người trong một ngày đang áp dụng (khóa chính sách {@code project.allocation_max_percent}). */
    int allocationLimitPercent();
}
