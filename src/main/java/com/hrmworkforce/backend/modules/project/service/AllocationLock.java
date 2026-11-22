package com.hrmworkforce.backend.modules.project.service;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Khóa theo người tới hết transaction khi tạo hoặc duyệt đề xuất phân bổ: hai đề xuất cho cùng một người chạy lần lượt,
 * không cùng lọt qua kiểm tra "đã có đề xuất đang chờ". Thứ tự khóa trong module: đơn duyệt (bộ máy duyệt khóa khi duyệt,
 * module khóa khi rút) → dòng dự án → người. Giữ đúng thứ tự này để hai thao tác không chờ nhau vòng tròn.
 * <p>
 * Trước workload bước 3 lớp này còn kiểm trần 100% ({@code AllocationLimitChecker}); nay tải tính từ task (README mục 7.2).
 */
@Component
@RequiredArgsConstructor
class AllocationLock {

    private final JdbcTemplate jdbcTemplate;

    void lock(UUID employeeId) {
        jdbcTemplate.query("select pg_advisory_xact_lock(hashtextextended(?, 0))", rs -> null,
                "allocation:" + employeeId);
    }
}
