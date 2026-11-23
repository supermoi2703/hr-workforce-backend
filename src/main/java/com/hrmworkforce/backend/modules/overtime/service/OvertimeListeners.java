package com.hrmworkforce.backend.modules.overtime.service;

import com.hrmworkforce.backend.modules.attendance.event.AttendancePunchRecordedEvent;
import com.hrmworkforce.backend.modules.leave.event.LeaveDaysChangedEvent;
import com.hrmworkforce.backend.modules.notification.service.NotificationService;
import com.hrmworkforce.backend.modules.overtime.enums.OvertimeStatus;
import com.hrmworkforce.backend.modules.overtime.event.OvertimeChangedEvent;
import com.hrmworkforce.backend.modules.overtime.event.OvertimeNoticeEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/*
 Phản ứng sau commit, mỗi việc một giao dịch riêng (lỗi chỉ ghi log, lần sau / job làm lại):
  - lần chấm mới: tính lại phiếu hiệu lực của ngày đó và hôm trước;
  - đơn nghỉ / WFH đổi: hủy phiếu chờ / hiệu lực rơi vào ngày nghỉ cả ngày đã duyệt;
  - phiếu vừa ACTIVE: chuyển lần chấm sau nửa đêm về ngày làm thêm, tính giờ;
  - thông báo cho người liên quan.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OvertimeListeners {

    private final OvertimeSettlementService settlementService;
    private final OvertimeService overtimeService;
    private final NotificationService notificationService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onPunch(AttendancePunchRecordedEvent event) {
        try {
            settlementService.recomputeDay(event.employeeId(), event.workDate());
        } catch (RuntimeException e) {
            log.warn("Could not recompute overtime of employee {} on {}", event.employeeId(), event.workDate(), e);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onLeaveDaysChanged(LeaveDaysChangedEvent event) {
        try {
            overtimeService.cancelForLeave(event.employeeId(), event.from(), event.to());
        } catch (RuntimeException e) {
            log.warn("Could not cancel overtime of employee {} from {} to {}", event.employeeId(), event.from(),
                    event.to(), e);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onOvertimeChanged(OvertimeChangedEvent event) {
        if (event.status() != OvertimeStatus.ACTIVE) {
            return;
        }
        try {
            settlementService.activate(event.overtimeId());
        } catch (RuntimeException e) {
            log.warn("Could not settle overtime {}", event.overtimeId(), e);
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onNotice(OvertimeNoticeEvent event) {
        try {
            notificationService.notifyEmployees(event.type(), event.employeeIds(), event.params(), event.link());
        } catch (RuntimeException e) {
            log.warn("Could not send {} notification", event.type(), e);
        }
    }
}
