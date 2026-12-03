package com.hrmworkforce.backend.modules.dashboard.spi;

import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.MonthAmount;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.Payslip;
import com.hrmworkforce.backend.modules.payroll.service.PayrollFundQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.YearMonth;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/*
 PayrollSource đọc các kỳ lương đã phát hành qua PayrollFundQueryService.
 Quỹ lương chỉ trả cho người có payroll:read; người khác nhận rỗng như khi chưa có nguồn. Phiếu gần nhất là phiếu của
 chính người xem nên không cần quyền.
 Chưa có kỳ nào phát hành trong khoảng thì trả rỗng, để giao diện hiện "Chờ dữ liệu" thay cho biểu đồ trống.
 */
@Component
@RequiredArgsConstructor
class PayrollQuerySource implements PayrollSource {

    static final String PAYROLL_READ = "payroll:read";

    private final PayrollFundQueryService fundQueryService;
    private final CurrentUserProvider currentUserProvider;

    @Override
    public Optional<Payslip> latestPayslip(UUID employeeId) {
        return fundQueryService.latestPublishedNet(employeeId)
                .map(row -> new Payslip(row.month().toString(), row.amount()));
    }

    @Override
    public Optional<List<MonthAmount>> monthlyFund(Collection<UUID> employeeIds, YearMonth from, YearMonth to) {
        if (employeeIds.isEmpty() || !currentUserProvider.hasPermission(PAYROLL_READ)) {
            return Optional.empty();
        }
        List<MonthAmount> months = fundQueryService.publishedGrossByMonth(employeeIds, from, to).stream()
                .map(row -> new MonthAmount(row.month().toString(), row.amount()))
                .toList();
        return months.isEmpty() ? Optional.empty() : Optional.of(months);
    }
}
