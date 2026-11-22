package com.hrmworkforce.backend.modules.project.service;

import java.time.LocalDate;

/**
 * Khoảng ngày hiệu lực của một việc (docs/de-xuat/goi-y-nhan-su-theo-task.md mục 5.1). Ngày nào việc có thì dùng ngày
 * đó; ngày nào trống mà việc nằm trong sprint thì lấy ngày tương ứng của sprint (sprint là vòng lặp ngắn, việc đưa vào
 * sprint là việc cam kết làm trong sprint). Không ghi ngược vào việc, nên sprint đổi ngày thì việc tự theo.
 * Không có sprint thì để trống: việc "chưa lên lịch", không tính vào tải.
 */
public record TaskSchedule(LocalDate start, LocalDate end) {

    public static final TaskSchedule UNSCHEDULED = new TaskSchedule(null, null);

    /**
     * @param plannedStart ngày bắt đầu dự kiến của việc, có thể null
     * @param due          hạn của việc, có thể null
     * @param sprintStart  ngày bắt đầu sprint chứa việc; null khi việc không thuộc sprint
     * @param sprintEnd    ngày kết thúc sprint chứa việc; null khi việc không thuộc sprint
     */
    public static TaskSchedule of(LocalDate plannedStart, LocalDate due, LocalDate sprintStart, LocalDate sprintEnd) {
        LocalDate start = plannedStart != null ? plannedStart : sprintStart;
        LocalDate end = due != null ? due : sprintEnd;
        if (start != null && end != null && start.isAfter(end)) {
            // Chỉ xảy ra khi một đầu lấy từ sprint (hai ngày của việc đã được kiểm start <= due). Giữ ngày của việc,
            // co đầu lấy từ sprint về đúng ngày đó: hạn trước khi sprint bắt đầu, hoặc bắt đầu sau khi sprint kết thúc.
            if (plannedStart == null) {
                start = end;
            } else {
                end = start;
            }
        }
        if (start == null && end == null) {
            return UNSCHEDULED;
        }
        return new TaskSchedule(start, end);
    }

    /** Có đủ hai đầu để rải giờ theo ngày. */
    public boolean scheduled() {
        return start != null && end != null;
    }
}
