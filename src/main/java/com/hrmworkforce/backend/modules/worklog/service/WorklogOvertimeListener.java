package com.hrmworkforce.backend.modules.worklog.service;

import com.hrmworkforce.backend.modules.overtime.event.OvertimeChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/*
 Phiếu làm thêm đổi trạng thái: tính lại ot_state các dòng log của người đó ngày đó sau commit (cùng mẫu
 TimesheetOvertimeListener). Lỗi chỉ ghi log: lần log / xoá sau của ngày đó tính lại.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class WorklogOvertimeListener {

    private final WorklogService worklogService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void onOvertimeChanged(OvertimeChangedEvent event) {
        try {
            worklogService.recomputeDay(event.employeeId(), event.workDate());
        } catch (RuntimeException e) {
            log.warn("Could not recompute worklogs of employee {} on {} after overtime {}", event.employeeId(),
                    event.workDate(), event.overtimeId(), e);
        }
    }
}
