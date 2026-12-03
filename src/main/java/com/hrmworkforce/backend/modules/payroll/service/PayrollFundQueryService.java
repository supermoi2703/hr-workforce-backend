package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.modules.payroll.repository.PayslipRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/*
 Số lương tổng hợp cho module khác (dashboard). Chỉ đọc kỳ đã phát hành (PUBLISHED, CLOSED): số của kỳ đang tính hoặc
 chờ duyệt còn đổi. Không tự kiểm quyền: người gọi kiểm payroll:read (quỹ lương) hoặc chỉ hỏi phiếu của chính mình.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class PayrollFundQueryService {

    private static final int CHUNK = 1000;

    private final PayslipRepository payslipRepository;

    public record MonthAmount(YearMonth month, BigDecimal amount) {
    }

    // Tổng Gross từng tháng trong [from, to] của các nhân viên; tháng không có kỳ đã phát hành thì không có trong kết quả.
    public List<MonthAmount> publishedGrossByMonth(Collection<UUID> employeeIds, YearMonth from, YearMonth to) {
        Map<YearMonth, BigDecimal> sums = new TreeMap<>();
        List<UUID> ids = new ArrayList<>(employeeIds);
        for (int i = 0; i < ids.size(); i += CHUNK) {
            for (PayslipRepository.MonthAmount row : payslipRepository.publishedGrossByMonth(
                    ids.subList(i, Math.min(ids.size(), i + CHUNK)), from.atDay(1), to.atDay(1))) {
                sums.merge(YearMonth.parse(row.getMonth()), row.getAmount(), BigDecimal::add);
            }
        }
        return sums.entrySet().stream().map(e -> new MonthAmount(e.getKey(), e.getValue())).toList();
    }

    public Optional<MonthAmount> latestPublishedNet(UUID employeeId) {
        return payslipRepository.latestPublishedNet(employeeId)
                .map(row -> new MonthAmount(YearMonth.parse(row.getMonth()), row.getAmount()));
    }
}
