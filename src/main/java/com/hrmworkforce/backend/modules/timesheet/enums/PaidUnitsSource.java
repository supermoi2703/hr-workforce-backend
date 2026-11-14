package com.hrmworkforce.backend.modules.timesheet.enums;

/*
 Nguồn quyết định công của một ngày (cột timesheet_days.paid_units_source, ck_timesheet_days_paid_units_source).
 Tên khớp CHECK trong DB nên không đổi. Hạng theo đặc tả TS-12 (chỉnh theo Q9): số nhỏ thắng số lớn; hạng 1, 2 (lễ,
 nghỉ tuần) và 5, 6 (nghỉ cả ngày, WFH) do calculator quyết nên không có trong enum.
 */
public enum PaidUnitsSource {
    SCAN(9, false),
    EXPLANATION(7, false),
    HR_DECISION(4, true),
    HR_ADJUST(3, true),
    INCIDENT(8, false);

    private final int rank;
    private final boolean beatsApprovedLeave;

    PaidUnitsSource(int rank, boolean beatsApprovedLeave) {
        this.rank = rank;
        this.beatsApprovedLeave = beatsApprovedLeave;
    }

    public int rank() {
        return rank;
    }

    // Thắng cả đơn nghỉ cả ngày / WFH được duyệt sau (Q9, G2); khi đó ngày gắn cờ xem lại.
    public boolean beatsApprovedLeave() {
        return beatsApprovedLeave;
    }
}
