package com.hrmworkforce.backend.modules.announcement.enums;

/**
 * Màu nhạt của một loại bài, chọn từ danh sách cố định (không nhập mã màu tự do) để giao diện luôn đồng bộ và không lỗi
 * ở chế độ tối. Frontend ánh xạ mỗi giá trị sang một cặp nền nhạt / chữ đậm cùng tông. Thêm màu: thêm giá trị ở đây, sửa
 * CHECK trong DB và thêm ánh xạ ở frontend.
 */
public enum CategoryColor {
    SLATE,
    BLUE,
    GREEN,
    AMBER,
    ROSE,
    VIOLET
}
