package com.hrmworkforce.backend.modules.kpi.enums;

// Kỳ KPI của cả công ty trong một tháng (ot-kpi.md mục 2.1). Tính máy được ở mọi trạng thái trừ LOCKED.
public enum KpiPeriodStatus {
    OPEN, RATING, REVIEW, LOCKED
}
