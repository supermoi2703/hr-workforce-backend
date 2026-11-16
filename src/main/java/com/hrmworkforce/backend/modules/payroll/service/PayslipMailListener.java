package com.hrmworkforce.backend.modules.payroll.service;

import com.hrmworkforce.backend.config.AsyncConfig;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/*
 Gửi mail thật chỉ sau khi giao dịch xếp hàng đã commit (không gửi cho dòng bị hủy), trên executor mail để không chặn
 request. Tách bean riêng vì @Async không có tác dụng khi gọi trong cùng class.
 */
@Component
@RequiredArgsConstructor
public class PayslipMailListener {

    private final PayslipMailSender sender;

    @Async(AsyncConfig.MAIL_EXECUTOR)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onQueued(PayslipMailQueuedEvent event) {
        sender.sendPending(event.periodId(), event.intro());
    }
}
