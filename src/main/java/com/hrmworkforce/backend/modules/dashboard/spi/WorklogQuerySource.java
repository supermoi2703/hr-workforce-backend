package com.hrmworkforce.backend.modules.dashboard.spi;

import com.hrmworkforce.backend.modules.worklog.service.WorklogQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/*
 WorklogSource đọc tổng phút log qua WorklogQueryService. Tập người đã được dashboard lọc theo quyền xem nên không kiểm
 quyền thêm. Không ai log trong kỳ vẫn trả map rỗng (thực tế 0%), khác "chưa có nguồn".
 */
@Component
@RequiredArgsConstructor
class WorklogQuerySource implements WorklogSource {

    private final WorklogQueryService worklogQueryService;

    @Override
    public Optional<Map<UUID, Integer>> loggedMinutes(Collection<UUID> employeeIds, LocalDate from, LocalDate to) {
        if (employeeIds.isEmpty()) {
            return Optional.of(Map.of());
        }
        return Optional.of(worklogQueryService.loggedMinutes(employeeIds, from, to));
    }
}
