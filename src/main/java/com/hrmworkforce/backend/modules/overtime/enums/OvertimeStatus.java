package com.hrmworkforce.backend.modules.overtime.enums;

import java.util.EnumSet;
import java.util.Set;

/*
 Trạng thái phiếu (ot-kpi.md mục 1.2). WAIT_EMPLOYEE chỉ cho ASSIGNED, WAIT_APPROVAL chỉ cho CLAIMED.
 HOLDING: phiếu còn giữ chỗ (tính trùng khung, trần ngày / tháng / năm).
 */
public enum OvertimeStatus {
    WAIT_EMPLOYEE, WAIT_APPROVAL, ACTIVE, REJECTED, CANCELLED, EXPIRED, SETTLED;

    public static final Set<OvertimeStatus> HOLDING = EnumSet.of(WAIT_EMPLOYEE, WAIT_APPROVAL, ACTIVE, SETTLED);
    public static final Set<OvertimeStatus> PENDING = EnumSet.of(WAIT_EMPLOYEE, WAIT_APPROVAL);
    public static final Set<OvertimeStatus> COUNTED = EnumSet.of(ACTIVE, SETTLED);

    public boolean isPending() {
        return PENDING.contains(this);
    }
}
