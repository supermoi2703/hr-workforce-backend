package com.hrmworkforce.backend.modules.project.enums;

/**
 * Mã lý do của một người được gợi ý cho việc (workload bước 4, README module project mục 7.3). Giao diện dịch theo mã,
 * lấy tối đa 3 ý theo thứ tự trả về.
 */
public enum SuggestionReasonCode {
    /** Đạt mọi kỹ năng yêu cầu ở mức tối thiểu. */
    SKILLS_MATCH,
    /** Có kỹ năng yêu cầu nhưng dưới mức tối thiểu: vẫn gợi ý, xếp sau. */
    BELOW_MIN_LEVEL,
    /** Có kỹ năng yêu cầu mới tự khai, chưa được quản lý xác nhận: xếp sau người đã xác nhận. */
    SKILL_UNCONFIRMED,
    /** Một việc đang làm kết thúc trước khi việc này bắt đầu (cùng dự án kèm mã việc; dự án khác không nêu tên). */
    ENDS_BEFORE_START,
    /** Nghỉ cả ngày đúng ngày hạn. */
    LEAVE_ON_DUE,
    /** Có ngày nghỉ đã duyệt trong khoảng của việc. */
    LEAVE_IN_RANGE,
    /** Chưa ở dự án: phải đề xuất vào dự án trước khi giao. */
    NOT_MEMBER,
    /** Còn việc chưa lên lịch (không có hạn, không trong sprint), chưa tính vào tải. */
    UNSCHEDULED_WORK
}
