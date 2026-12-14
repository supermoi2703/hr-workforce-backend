package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.modules.leave.event.LeaveDaysChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/*
 Đơn nghỉ được duyệt hoặc được hủy thì tính lại các ngày đã qua trong khoảng nghỉ, sau khi quyết định đã commit.
 Lỡ lỗi thì lần đọc bảng công sau vẫn tính lại, nên chỉ ghi log. Ngày thuộc kỳ LOCKED không được tính lại mà thành cờ
 thay đổi muộn (TimesheetLateChangeService).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TimesheetLeaveListener {

    private final TimesheetService timesheetService;
    private final TimesheetLateChangeService lateChangeService;
    private final TimesheetPeriodGuard periodGuard;

    @EventListener
    public void checkOfficeClosing(LeaveDaysChangedEvent event) {
        periodGuard.assertNotFrozen(event.employeeId(), event.from(), event.to());
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onLeaveDaysChanged(LeaveDaysChangedEvent event) {
        try {
            timesheetService.recompute(event.employeeId(), event.from(), event.to());
            // Ngày thuộc kỳ đã LOCKED bị recompute bỏ qua: ghi cờ để lương tạo ADJUST kỳ sau (TS-48).
            lateChangeService.recordLeaveDaysChanged(event.employeeId(), event.from(), event.to());
        } catch (RuntimeException e) {
            log.warn("Could not recompute timesheet of employee {} from {} to {}", event.employeeId(), event.from(),
                    event.to(), e);
        }
    }
}
