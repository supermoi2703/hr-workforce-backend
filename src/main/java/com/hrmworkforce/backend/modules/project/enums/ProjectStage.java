package com.hrmworkforce.backend.modules.project.enums;

/**
 * Tình trạng của dự án theo ngày, để lọc danh sách: khớp đúng nhãn frontend hiện trên thẻ / bảng ({@code deadlineState}
 * trong {@code features/projects/rules.ts}). Năm giá trị không chồng nhau. Không lưu trong DB, tính từ trạng thái và
 * ngày bắt đầu / kết thúc dự kiến so với hôm nay (giờ Việt Nam).
 */
public enum ProjectStage {
    /** Đang chạy, ngày bắt đầu sau hôm nay. */
    NOT_STARTED,
    /** Đang chạy, đã bắt đầu, chưa có ngày kết thúc hoặc còn hơn {@code ENDING_SOON_DAYS} ngày. */
    RUNNING,
    /** Đang chạy, kết thúc trong {@code ENDING_SOON_DAYS} ngày tới (tính cả hôm nay). */
    ENDING_SOON,
    /** Đang chạy, đã qua ngày kết thúc dự kiến mà chưa đóng. */
    OVERDUE,
    /** Đã đóng. */
    CLOSED
}
