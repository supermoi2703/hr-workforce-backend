package com.hrmworkforce.backend.modules.project.enums;

/**
 * Người đang đăng nhập xem được lịch phân bổ của những ai (README module project mục 8.6). Frontend dùng để chọn kiểu ô
 * chọn người trên trang {@code /allocations}.
 */
public enum AllocationViewerReach {
    /** Chỉ chính mình: không có ô chọn người. */
    SELF,
    /** Một nhóm có hạn (cấp dưới trên sơ đồ, văn phòng của HR): danh sách chọn sẵn. */
    SCOPED,
    /** Mọi người (giám đốc, HR toàn công ty, Admin): ô tìm theo tên hoặc mã. */
    ALL
}
