package com.hrmworkforce.backend.modules.timesheet.enums;

/*
 Trạng thái giải trình công (cột attendance_explanations.status, ck_attendance_explanations_status).
 PENDING: đang chờ người xử lý (HR với ngày MISSING_OUT, quản lý trực tiếp với loại khác); APPROVED: đã duyệt và áp
 vào ngày công; REJECTED: bị từ chối, ngày công không đổi; WITHDRAWN: nhân viên đã hủy khi còn chờ.
 */
public enum ExplanationStatus {
    PENDING, APPROVED, REJECTED, WITHDRAWN
}
