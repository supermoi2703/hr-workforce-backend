package com.hrmworkforce.backend.modules.payroll.enums;

// Mã khoản nhập (payroll_inputs.code). Khoản tiền dùng amount; giờ OT và hệ số KPI dùng quantity.
public enum PayrollInputCode {
    BONUS(true, true), KPI_BONUS(true, true), ADJUST(true, true),
    OT_HOURS_NORMAL(false, false), OT_HOURS_WEEKLY_OFF(false, false), OT_HOURS_HOLIDAY(false, false),
    // Giờ làm thêm ban đêm (22:00-06:00) theo loại ngày. Có bất kỳ mã OT_HOURS_* nào thì thay cả sáu số của hệ thống.
    OT_HOURS_NIGHT_NORMAL(false, false), OT_HOURS_NIGHT_WEEKLY_OFF(false, false), OT_HOURS_NIGHT_HOLIDAY(false, false),
    KPI_COEFFICIENT(false, false);

    private final boolean money;
    // Cho phép nhiều dòng hiện hành cùng (kỳ, nhân viên, mã); các mã còn lại chỉ một dòng hiện hành.
    private final boolean repeatable;

    PayrollInputCode(boolean money, boolean repeatable) {
        this.money = money;
        this.repeatable = repeatable;
    }

    public boolean isMoney() {
        return money;
    }

    public boolean isRepeatable() {
        return repeatable;
    }

    public boolean isOvertime() {
        return name().startsWith("OT_HOURS_");
    }
}
