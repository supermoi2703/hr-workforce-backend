package com.hrmworkforce.backend.modules.transfer.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Hằng ngày đầu ngày giờ Việt Nam: điều chuyển đã duyệt tới ngày hiệu lực thì hồ sơ đổi sang đơn vị mới. Lỡ một lần chạy thì
 * lần sau vẫn bắt được (dựa vào trạng thái APPROVED và ngày hiệu lực, không dựa vào "hôm nay" của lần chạy trước).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TransferEffectiveJob {

    private final TransferService transferService;

    @Scheduled(cron = "${app.transfer.effective-cron:0 20 0 * * *}", zone = "Asia/Ho_Chi_Minh")
    public int run() {
        int processed = transferService.applyDueTransfers();
        if (processed > 0) {
            log.info("Processed {} transfer(s) that reached their effective date", processed);
        }
        return processed;
    }
}
