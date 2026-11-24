package com.hrmworkforce.backend.modules.kpi.dto;

import com.hrmworkforce.backend.modules.kpi.enums.KpiStatus;

import java.math.BigDecimal;

/*
 Hệ số KPI của một người trong một tháng cho module khác (hợp đồng luong-kpi-cong-giao-tiep.md mục 2).
  - coefficient: hệ số đạt (0..trần, 3 chữ số), null khi chưa có (NOT_STARTED, hoặc không có thành phần nào để tính).
  - reason: mã ngắn giải thích (hằng số REASON_*), null khi đã khóa theo số máy.
 */
public record KpiCoefficient(BigDecimal coefficient, KpiStatus status, String reason) {

    // Chưa tính KPI tháng này cho người đó.
    public static final String REASON_NOT_COMPUTED = "NOT_COMPUTED";
    // Có số máy nhưng sếp trực tiếp chưa khóa.
    public static final String REASON_NOT_LOCKED = "NOT_LOCKED";
    // Đã khóa với hệ số sếp trực tiếp sửa (có lý do trong dòng KPI).
    public static final String REASON_ADJUSTED = "ADJUSTED";
    // Không có thành phần nào để tính (không task, không công chuẩn, không điểm PM).
    public static final String REASON_NO_DATA = "NO_DATA";
}
