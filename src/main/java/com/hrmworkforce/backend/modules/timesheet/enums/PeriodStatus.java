package com.hrmworkforce.backend.modules.timesheet.enums;

// Trạng thái kỳ công (mức công). Khớp ck_timesheet_periods_status. Không có đường từ LOCKED về OPEN (TS-49).
public enum PeriodStatus {
    OPEN, LOCKED
}
