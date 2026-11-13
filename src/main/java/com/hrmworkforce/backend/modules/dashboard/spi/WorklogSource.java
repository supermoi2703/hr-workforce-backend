package com.hrmworkforce.backend.modules.dashboard.spi;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Giờ log thực tế cho utilization thực tế (3.6). Module {@code worklog} chưa có service public: bản hiện tại là
 * {@link PendingSources}, trả rỗng. Khi có {@code WorklogQueryService} thì thay bản cài đặt, không đổi dashboard.
 */
public interface WorklogSource {

    /** Phút đã log của từng người trong [from, to]; rỗng = chưa có nguồn. Người không log thì không có trong map. */
    Optional<Map<UUID, Integer>> loggedMinutes(Collection<UUID> employeeIds, LocalDate from, LocalDate to);
}
