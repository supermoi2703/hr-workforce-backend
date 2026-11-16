package com.hrmworkforce.backend.modules.payroll.service;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/*
 Bản mặc định tạm: chưa có nguồn lương hiệu suất nên không ai có phần biến đổi (V = 0).
 Thay bằng bản đọc từ hợp đồng khi cột đó có (xem PerformancePaySource).
 */
@Component
class DefaultPerformancePaySource implements PerformancePaySource {

    @Override
    public Map<UUID, BigDecimal> potentialOf(Collection<UUID> employeeIds, YearMonth month) {
        return Map.of();
    }
}
