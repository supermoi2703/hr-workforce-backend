package com.hrmworkforce.backend.modules.project.enums;

public enum CapacityFlag {
    OVERLOADED,
    ON_LEAVE,
    IDLE,
    /** Tuần sau hạn xa nhất của các việc đã lên lịch: chưa có việc được xếp, không kết luận là rảnh. */
    NOT_PLANNED
}
