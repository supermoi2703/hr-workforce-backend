package com.hrmworkforce.backend.modules.timesheet.exception;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.Blocker;

import java.util.List;

/*
 Chốt kỳ bị chặn vì còn ngày MISSING_OUT chưa quyết (409 LOCK_BLOCKED_MISSING_OUT). Mang danh sách ngày chặn
 (tối đa MAX_BLOCKERS dòng) và tổng số để TimesheetExceptionHandler đưa vào body.
 */
public class LockBlockedException extends BusinessException {

    private final transient List<Blocker> blockers;
    private final long total;

    public LockBlockedException(List<Blocker> blockers, long total) {
        super(ErrorCode.LOCK_BLOCKED_MISSING_OUT,
                "%d missing check-out day(s) are still waiting for an HR decision".formatted(total));
        this.blockers = blockers;
        this.total = total;
    }

    public List<Blocker> getBlockers() {
        return blockers;
    }

    public long getTotal() {
        return total;
    }
}
