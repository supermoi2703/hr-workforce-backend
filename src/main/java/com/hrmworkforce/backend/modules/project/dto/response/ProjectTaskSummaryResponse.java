package com.hrmworkforce.backend.modules.project.dto.response;

/**
 * Tóm tắt việc của một dự án ở danh sách dự án, đếm như tab Tổng quan: bỏ việc đã huỷ và việc chung (họp, đào tạo).
 *
 * @param total   số việc tính tiến độ
 * @param done    số việc đã xong
 * @param overdue số việc còn mở đã quá hạn
 */
public record ProjectTaskSummaryResponse(int total, int done, int overdue) {

    public static final ProjectTaskSummaryResponse EMPTY = new ProjectTaskSummaryResponse(0, 0, 0);
}
