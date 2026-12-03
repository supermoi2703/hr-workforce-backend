package com.hrmworkforce.backend.modules.dashboard.spi;

import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.MonthAmount;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.Payslip;

import java.time.YearMonth;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

// Lương cho dashboard (3.6), cài đặt bởi PayrollQuerySource: chỉ đọc kỳ đã phát hành.
public interface PayrollSource {

    // Phiếu lương gần nhất đã phát hành; rỗng = chưa có phiếu.
    Optional<Payslip> latestPayslip(UUID employeeId);

    // Tổng Gross từng tháng trong [from, to]; rỗng = không có quyền payroll:read hoặc chưa có kỳ đã phát hành.
    Optional<List<MonthAmount>> monthlyFund(Collection<UUID> employeeIds, YearMonth from, YearMonth to);
}
