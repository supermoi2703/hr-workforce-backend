package com.hrmworkforce.backend.modules.dashboard.spi;

import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.MonthAmount;
import com.hrmworkforce.backend.modules.dashboard.dto.DashboardDtos.Payslip;

import java.time.YearMonth;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Lương cho dashboard (3.6). Chưa có module lương: bản hiện tại là {@link PendingSources}. */
public interface PayrollSource {

    /** Phiếu lương gần nhất đã chốt; rỗng = chưa có nguồn hoặc chưa có phiếu. */
    Optional<Payslip> latestPayslip(UUID employeeId);

    /** Tổng quỹ lương từng tháng trong [from, to]; rỗng = chưa có nguồn. */
    Optional<List<MonthAmount>> monthlyFund(Collection<UUID> employeeIds, YearMonth from, YearMonth to);
}
