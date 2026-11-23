package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.modules.overtime.enums.OvertimeStatus;
import com.hrmworkforce.backend.modules.overtime.event.OvertimeChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/*
 Phiếu làm thêm đổi trạng thái hoặc đổi giờ: tính lại bảng công ngày đó sau commit (cùng mẫu TimesheetLeaveListener).
 Phiếu hiệu lực / đã tính của ngày thuộc kỳ LOCKED thì ghi cờ thay đổi muộn OVERTIME_APPROVED (một cờ mỗi phiếu).
 Lỗi chỉ ghi log: lần đọc bảng công sau vẫn tính lại.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TimesheetOvertimeListener {

    private final TimesheetService timesheetService;
    private final TimesheetLateChangeService lateChangeService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onOvertimeChanged(OvertimeChangedEvent event) {
        try {
            timesheetService.recompute(event.employeeId(), event.workDate());
            if (OvertimeStatus.COUNTED.contains(event.status())) {
                lateChangeService.recordOvertimeApproved(event.employeeId(), event.workDate(), event.overtimeId());
            }
        } catch (RuntimeException e) {
            log.warn("Could not apply overtime {} to the timesheet of employee {} on {}", event.overtimeId(),
                    event.employeeId(), event.workDate(), e);
        }
    }
}
