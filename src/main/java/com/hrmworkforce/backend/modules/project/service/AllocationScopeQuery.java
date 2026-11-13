package com.hrmworkforce.backend.modules.project.service;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Service public: người đang đăng nhập xem được % phân bổ của ai. Cùng luật với lịch {@code /allocations} và ô chọn người
 * (README module project mục 8.6), để dashboard 3.6 và AI-3 không phải chép lại luật.
 */
public interface AllocationScopeQuery {

    /** {@code Optional.empty()} = mọi người; ngược lại = tập xem được, gồm chính mình nếu có hồ sơ. */
    Optional<Set<UUID>> viewableEmployees();

    boolean canView(UUID employeeId);
}
