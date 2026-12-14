package com.hrmworkforce.backend.modules.notification.enums;

/**
 * Loại thông báo. Frontend dịch theo {@code Notifications.types.<TYPE>} với tham số trong {@code params}: thêm loại mới
 * phải thêm câu ở cả messages/en.json và messages/vi.json. Tham số từng loại: README module mục 2.
 */
public enum NotificationType {
    /** Có đơn chờ mình duyệt ở bước hiện tại. params: requestId, approvalType, title */
    APPROVAL_PENDING,
    /** Bước đang chờ vừa được giao lại cho mình. params: requestId, approvalType, title */
    APPROVAL_REASSIGNED,
    /** Đơn mình tạo / theo dõi đã kết thúc. params: requestId, approvalType, title, status, comment (lý do) */
    APPROVAL_COMPLETED,
    /** Cấp dưới vừa khai / đổi mức kỹ năng, chờ xác nhận. params: employeeId, employeeName, skillCode, level */
    SKILL_DECLARED,
    /** Kỹ năng của mình vừa được xác nhận / chốt mức. params: skillCode, selfLevel, confirmedLevel, note */
    SKILL_CONFIRMED,
    /** Mình thôi được phân bổ vào dự án. params: projectCode, lastDay */
    ALLOCATION_ENDED,
    /** Mình vừa được giao làm PM. params: projectCode, effectiveFrom */
    PROJECT_MANAGER_ASSIGNED,
    /** Mình thôi làm PM. params: projectCode, effectiveFrom */
    PROJECT_MANAGER_REMOVED,
    /** Hợp đồng của một nhân viên trong văn phòng sắp hết hạn. params: contractId, employeeId, employeeName, endDate */
    CONTRACT_EXPIRING,
    /** Hôm trước quên chấm giờ ra. params: workDate */
    MISSING_CHECKOUT,
    /** Phiếu lương của mình đã được phát hành. params: period (yyyy-MM), complaintDeadline (yyyy-MM-dd) */
    PAYSLIP_PUBLISHED,
    /** Bảng tin có bài mới thuộc đối tượng của mình. params: announcementId, title */
    ANNOUNCEMENT_PUBLISHED,
    // PM giao làm thêm giờ cho mình. params: requestId, taskKey, workDate, startTime, endTime, assignerName
    OVERTIME_ASSIGNED,
    // Nhân viên trả lời phiếu mình giao. params: requestId, employeeName, taskKey, workDate, accepted
    OVERTIME_RESPONDED,
    // Phiếu làm thêm của mình bị hủy. params: requestId, taskKey, workDate, cause (PM, LEAVE, EXPIRED)
    OVERTIME_CANCELLED,
    // HR mở cho PM chấm KPI tháng; mình là PM của dự án có người cần chấm. params: month (yyyy-MM)
    KPI_RATING_OPENED,
    // HR mở bước sếp trực tiếp xem KPI tháng; mình có cấp dưới cần xem và khóa. params: month
    KPI_REVIEW_READY,
    // Sếp trực tiếp đã khóa KPI tháng của mình. params: month
    KPI_LOCKED,
    // Có yêu cầu rút đồng ý đang chờ HR. Mở danh sách theo phạm vi, không đính kèm dữ liệu nhân viên.
    FACE_CONSENT_WITHDRAWAL_REQUESTED,
    // HR vừa đăng ký (hoặc đăng ký lại) khuôn mặt của mình. params: photoCount
    FACE_ENROLLED,
    // Người quản lý việc xoá một dòng log giờ của mình. params: taskKey, workDate, minutes, deletedByName
    WORKLOG_DELETED,
    // Có thắc mắc bảng công mới đang chờ HR. params: employeeName, month
    TIMESHEET_DISPUTE_SENT,
    // HR đã trả lời thắc mắc bảng công của mình. params: month
    TIMESHEET_DISPUTE_HANDLED,
    TIMESHEET_OFFICE_REOPENED,
    TIMESHEET_OFFICES_CLOSED
}
