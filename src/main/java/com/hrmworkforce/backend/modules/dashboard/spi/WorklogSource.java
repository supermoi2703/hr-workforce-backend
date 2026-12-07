package com.hrmworkforce.backend.modules.dashboard.spi;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Giờ log cho tỷ lệ sử dụng thực tế (3.6). Bản cài đặt: {@link WorklogQuerySource}, đọc qua
 * {@code WorklogQueryService} của module {@code worklog}.
 */
public interface WorklogSource {

    /** Phút đã log của từng người trong [from, to]; rỗng = chưa có nguồn. Người không log thì không có trong map. */
    Optional<Map<UUID, Integer>> loggedMinutes(Collection<UUID> employeeIds, LocalDate from, LocalDate to);
}
