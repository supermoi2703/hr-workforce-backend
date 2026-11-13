package com.hrmworkforce.backend.modules.dashboard.spi;

import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.MonthAmount;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.Payslip;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Nguồn chưa có: mọi hàm trả rỗng, frontend hiện "Chờ dữ liệu". Khi module của người khác có service đọc, viết bản cài đặt
 * thật của interface tương ứng và bỏ interface đó khỏi class này (README module dashboard mục 4).
 */
@Component
class PendingSources implements WorklogSource, TimesheetSource, PayrollSource {

    @Override
    public Optional<Map<UUID, Integer>> loggedMinutes(Collection<UUID> employeeIds, LocalDate from, LocalDate to) {
        return Optional.empty();
    }

    @Override
    public Optional<Integer> lateRatePercent(Collection<UUID> employeeIds, LocalDate from, LocalDate to) {
        return Optional.empty();
    }

    @Override
    public Optional<Integer> attendanceRatePercent(Collection<UUID> employeeIds, LocalDate day) {
        return Optional.empty();
    }

    @Override
    public Optional<Payslip> latestPayslip(UUID employeeId) {
        return Optional.empty();
    }

    @Override
    public Optional<List<MonthAmount>> monthlyFund(Collection<UUID> employeeIds, YearMonth from, YearMonth to) {
        return Optional.empty();
    }
}
