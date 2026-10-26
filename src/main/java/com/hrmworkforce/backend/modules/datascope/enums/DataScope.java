package com.hrmworkforce.backend.modules.datascope.enums;

/**
 * Phạm vi dữ liệu, xếp từ hẹp đến rộng (thứ tự khai báo = độ rộng, dùng {@link #widest} để gộp nhiều role).
 */
public enum DataScope {
    /** Chỉ dữ liệu của chính mình */
    SELF,
    /** Đội mình quản lý (gồm cả mình) */
    TEAM,
    /** Văn phòng của mình */
    OFFICE,
    /** Toàn công ty */
    ALL;

    public static DataScope widest(DataScope a, DataScope b) {
        return a.ordinal() >= b.ordinal() ? a : b;
    }
}
