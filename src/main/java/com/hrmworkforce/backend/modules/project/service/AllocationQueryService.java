package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.project.dto.AllocationView;
import com.hrmworkforce.backend.modules.project.service.WorkloadService.PersonWorkload;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Service public về "% thời gian của từng người cho từng dự án", cho dashboard 3.6. Từ workload bước 3 (README mục 7.2)
 * % không còn nhập tay mà <b>tính ra</b>: mỗi (người, dự án, tuần) một dòng, % = giờ task của dự án đó rải vào tuần ÷ năng
 * lực tuần của người đó. Dự án người đó đang tham gia (PM, thành viên) luôn có dòng, kể cả 0%; người quan sát không tính.
 * <p>
 * Dự án đã đóng không tính; dòng không có ngày kết thúc chỉ tính tới ngày kết thúc dự kiến của dự án. Không lọc theo người
 * đang đăng nhập: module gọi tự áp phạm vi xem ({@link AllocationScopeQuery}).
 */
public interface AllocationQueryService {

    /** Các dòng theo tuần giao với [from, to], cắt theo [from, to]. */
    List<AllocationView> allocationsOf(UUID employeeId, LocalDate from, LocalDate to);

    /** Như {@link #allocationsOf(UUID, LocalDate, LocalDate)} cho nhiều người, đọc một lần. */
    List<AllocationView> allocationsOf(Collection<UUID> employeeIds, LocalDate from, LocalDate to);

    /**
     * Như trên với tải đã tính sẵn ({@link WorkloadService#workload}), khi module gọi cần cả vùng tải: không tính hai lần.
     */
    List<AllocationView> allocationsOf(Map<UUID, PersonWorkload> workloads, LocalDate from, LocalDate to);

    /** Tổng % trong tuần chứa ngày {@code day}. */
    int allocatedPercentOn(UUID employeeId, LocalDate day);

    /**
     * Mốc "đủ việc" của % tính ra: luôn 100 (tải bằng năng lực). Ngưỡng vàng / đỏ xem {@link WorkloadService#thresholds()}.
     */
    int allocationLimitPercent();
}
