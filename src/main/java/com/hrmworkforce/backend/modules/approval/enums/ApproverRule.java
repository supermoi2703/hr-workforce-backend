package com.hrmworkforce.backend.modules.approval.enums;

/** Cách tìm người duyệt của một bước (khớp ck_approval_steps_rule). Người được tìm khi bước BẮT ĐẦU. */
public enum ApproverRule {
    /** Quản lý trực tiếp của người tạo (OrgDirectory.managerOf). */
    DIRECT_MANAGER,
    /** Trưởng phòng của người tạo (OrgDirectory.departmentHeadOf). */
    DEPARTMENT_HEAD,
    /** HR đang hoạt động thuộc văn phòng của người tạo. */
    OFFICE_HR,
    /** Danh sách nhân viên do module chỉ định (vd PM của dự án). */
    SPECIFIC
}
