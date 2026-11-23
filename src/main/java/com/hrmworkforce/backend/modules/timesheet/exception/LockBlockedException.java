package com.hrmworkforce.backend.modules.timesheet.exception;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.timesheet.dto.TimesheetPeriodDtos.Blocker;

import java.util.List;

/*
 Chốt kỳ bị chặn vì còn ngày MISSING_OUT chưa quyết (409 LOCK_BLOCKED_MISSING_OUT) hoặc phiếu làm thêm còn chờ
 (409 LOCK_BLOCKED_PENDING_OVERTIME). Mang danh sách ngày chặn
 (tối đa MAX_BLOCKERS dòng) và tổng số để TimesheetExceptionHandler đưa vào body.
 */
public class LockBlockedException extends BusinessException {

    private final transient List<Blocker> blockers;
    private final long total;

    public LockBlockedException(List<Blocker> blockers, long total) {
        this(blockers, total, ErrorCode.LOCK_BLOCKED_MISSING_OUT);
    }

    // LOCK_BLOCKED_MISSING_OUT khi còn ngày thiếu giờ ra, LOCK_BLOCKED_PENDING_OVERTIME khi chỉ còn phiếu làm thêm.
    public LockBlockedException(List<Blocker> blockers, long total, ErrorCode code) {
        super(code, code == ErrorCode.LOCK_BLOCKED_PENDING_OVERTIME
                ? "%d overtime request(s) are still waiting for the employee or the approver".formatted(total)
                : "%d missing check-out day(s) or pending overtime request(s) still block the lock".formatted(total));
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
