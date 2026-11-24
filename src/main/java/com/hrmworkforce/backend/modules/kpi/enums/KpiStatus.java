package com.hrmworkforce.backend.modules.kpi.enums;

/*
 Trạng thái trả cho module khác (hợp đồng luong-kpi-cong-giao-tiep.md mục 2): NOT_STARTED khi người đó chưa có dòng
 KPI của tháng, IN_REVIEW khi có số máy nhưng chưa khóa, LOCKED khi đã khóa.
 */
public enum KpiStatus {
    NOT_STARTED, IN_REVIEW, LOCKED
}
