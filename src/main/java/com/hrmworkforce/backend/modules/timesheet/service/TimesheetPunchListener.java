package com.hrmworkforce.backend.modules.timesheet.service;

import com.hrmworkforce.backend.modules.attendance.event.AttendancePunchRecordedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/*
 Có lần chấm mới thì tính lại bảng công ngày đó, sau khi lần chấm đã commit (lỗi ở đây không làm mất lần chấm).
 Lỡ lỗi thì lần đọc bảng công sau vẫn tính lại, nên chỉ ghi log.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TimesheetPunchListener {

    private final TimesheetService timesheetService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onPunchRecorded(AttendancePunchRecordedEvent event) {
        try {
            timesheetService.recompute(event.employeeId(), event.workDate());
        } catch (RuntimeException e) {
            log.warn("Could not recompute timesheet of employee {} on {}", event.employeeId(), event.workDate(), e);
        }
    }
}
