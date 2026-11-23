package com.hrmworkforce.backend.modules.overtime.service;

import com.hrmworkforce.backend.modules.overtime.entity.OvertimeRequest;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeStatus;
import com.hrmworkforce.backend.modules.overtime.repository.OvertimeRequestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.UUID;

/*
 Mỗi vài phút: phiếu được giao quá giờ bắt đầu mà chưa trả lời thì EXPIRED (báo nhân viên), phiếu hiệu lực đã qua giờ
 kết thúc thì tính giờ (đủ cặp lần chấm thì SETTLED). Mỗi phiếu một giao dịch; chạy lại không sao.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OvertimeJob {

    private final OvertimeRequestRepository repository;
    private final OvertimeSettlementService settlementService;
    private final OvertimeService overtimeService;
    private final Clock clock;

    @Scheduled(fixedDelayString = "${app.overtime.job-delay:PT5M}",
            initialDelayString = "${app.overtime.job-initial-delay:PT1M}")
    public int run() {
        int done = 0;
        for (OvertimeRequest r : repository.findByStatusAndStartAtLessThanEqual(OvertimeStatus.WAIT_EMPLOYEE,
                clock.instant())) {
            done += safely(r.getId(), () -> overtimeService.expire(r.getId()));
        }
        for (OvertimeRequest r : repository.findByStatusAndEndAtLessThanEqual(OvertimeStatus.ACTIVE,
                clock.instant())) {
            done += safely(r.getId(), () -> settlementService.recompute(r.getId()));
        }
        return done;
    }

    private int safely(UUID id, java.util.function.BooleanSupplier step) {
        try {
            return step.getAsBoolean() ? 1 : 0;
        } catch (RuntimeException e) {
            log.warn("Overtime job failed on {}", id, e);
            return 0;
        }
    }
}
