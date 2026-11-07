package com.hrmworkforce.backend.modules.contract.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Hằng ngày đầu ngày giờ Việt Nam: hợp đồng tới ngày bắt đầu thì employees.employment_type đổi theo. Lỡ một lần chạy thì
 * lần sau vẫn bắt được (dựa vào cột employment_synced, không dựa vào "hôm nay").
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ContractEffectiveJob {

    private final ContractAdminService contractAdminService;

    @Scheduled(cron = "${app.contract.effective-cron:0 15 0 * * *}", zone = "Asia/Ho_Chi_Minh")
    public int run() {
        int synced = contractAdminService.syncDueContracts();
        if (synced > 0) {
            log.info("Synced employment type for {} contract(s)", synced);
        }
        return synced;
    }
}
