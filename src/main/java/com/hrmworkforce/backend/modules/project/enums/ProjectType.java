package com.hrmworkforce.backend.modules.project.enums;

/**
 * Loại dự án ({@code docs/06} C4). Thêm loại = thêm giá trị enum + sửa CHECK bằng migration mới.
 */
public enum ProjectType {
    /** Tính theo giờ. */
    TIME_AND_MATERIAL,
    /** Trọn gói. */
    FIXED_PRICE,
    ODC,
    PRODUCT,
    TRAINING,
    INTERNAL
}
