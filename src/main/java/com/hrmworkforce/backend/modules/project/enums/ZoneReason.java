package com.hrmworkforce.backend.modules.project.enums;

/** Vì sao một người ở vùng vàng hoặc đỏ (README module project mục 7.2). */
public enum ZoneReason {
    /** Có tuần tải trên 100% năng lực (vàng), hoặc trên mốc vàng (đỏ). */
    WEEK_OVER_CAPACITY,
    /** Có tuần còn việc nhưng không có năng lực (nghỉ cả tuần, nghỉ dài): đỏ. */
    NO_CAPACITY,
    /** Có ngày tải (không tính phần quá hạn) quá trần giờ một ngày: đỏ. */
    DAY_OVER_MAX,
    /** Tổng giờ vượt năng lực của các tuần trong một tháng quá trần: đỏ. */
    MONTH_OVERTIME
}
