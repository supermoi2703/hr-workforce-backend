package com.hrmworkforce.backend.common.time;

import java.time.ZoneId;

/**
 * Múi giờ nghiệp vụ của công ty: "hôm nay" của ngày hiệu lực chính sách, kỳ lương, ngày bắt đầu giữ chức...
 * {@code Clock} của app dùng múi giờ này (ClockConfig), nên {@code LocalDate.now(clock)} là ngày Việt Nam.
 * Thời điểm ({@code Instant}) vẫn lưu UTC. Chấm công / bảng công dùng múi giờ của từng văn phòng (offices.timezone).
 */
public final class BusinessTime {

    public static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private BusinessTime() {
    }
}
