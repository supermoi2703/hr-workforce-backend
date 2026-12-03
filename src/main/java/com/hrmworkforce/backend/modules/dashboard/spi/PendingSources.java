package com.hrmworkforce.backend.modules.dashboard.spi;

import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.util.Collection;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Nguồn chưa có: mọi hàm trả rỗng, frontend hiện "Chờ dữ liệu". Khi module của người khác có service đọc, viết bản cài đặt
 * thật của interface tương ứng và bỏ interface đó khỏi class này (README module dashboard mục 4).
 */
@Component
class PendingSources implements WorklogSource {

    @Override
    public Optional<Map<UUID, Integer>> loggedMinutes(Collection<UUID> employeeIds, LocalDate from, LocalDate to) {
        return Optional.empty();
    }
}
