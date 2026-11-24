package com.hrmworkforce.backend.modules.kpi.service;

import com.hrmworkforce.backend.modules.kpi.entity.KpiPeriod;
import com.hrmworkforce.backend.modules.kpi.enums.KpiPeriodStatus;
import com.hrmworkforce.backend.modules.kpi.repository.KpiPeriodRepository;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.YearMonth;
import java.util.Set;
import java.util.TreeSet;

/*
 Mỗi đêm tính lại KPI máy của các tháng chưa khóa: tháng này, tháng trước, và tháng cũ hơn đang mở (HR vừa mở khóa).
 Tháng LOCKED và dòng LOCKED không bị đụng (KpiComputeService). Mỗi tháng một giao dịch; lỗi chỉ ghi log, đêm sau làm
 lại. Giờ chạy app.kpi.recompute-cron theo giờ văn phòng.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class KpiRecomputeJob {

    private final KpiPeriodRepository periodRepository;
    private final KpiComputeService computeService;
    private final Clock clock;

    @Scheduled(cron = "${app.kpi.recompute-cron:0 30 1 * * *}", zone = OrgConstants.DEFAULT_TIMEZONE)
    public int run() {
        YearMonth current = YearMonth.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
        Set<YearMonth> months = new TreeSet<>(Set.of(current, current.minusMonths(1)));
        for (KpiPeriod p : periodRepository.findByStatusNotAndPeriodMonthLessThanEqual(KpiPeriodStatus.LOCKED,
                current.atDay(1))) {
            months.add(YearMonth.from(p.getPeriodMonth()));
        }
        int done = 0;
        for (YearMonth month : months) {
            try {
                if (!computeService.computeAll(month).periodLocked()) {
                    done++;
                }
            } catch (RuntimeException e) {
                log.warn("KPI recompute failed for {}", month, e);
            }
        }
        return done;
    }
}
