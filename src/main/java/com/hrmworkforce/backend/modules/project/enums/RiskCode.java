package com.hrmworkforce.backend.modules.project.enums;

public enum RiskCode {
    DUE_ON_LEAVE,
    NOT_ENOUGH_TIME,
    OVERDUE,
    LEAVE_BEFORE_DUE,
    BLOCKED,
    // Người làm đã rời dự án, nghỉ việc hoặc đang nghỉ dài hạn: phải giao lại.
    ASSIGNEE_UNAVAILABLE
}
