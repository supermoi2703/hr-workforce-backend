package com.hrmworkforce.backend.modules.project.enums;

/**
 * Giai đoạn của nhóm công việc; chỉ để gom nhóm (ô chọn, trang danh mục, màu thanh Gantt), không vào cách tính tải. Ba
 * giai đoạn theo vòng đời phần mềm, thêm "quản lý & hỗ trợ" cho việc không làm ra sản phẩm (họp, quản lý dự án, hỗ trợ
 * người dùng, đào tạo).
 */
public enum WorkPhase {
    ANALYSIS_DESIGN,
    DEVELOPMENT,
    TESTING_OPERATIONS,
    MANAGEMENT_SUPPORT
}
