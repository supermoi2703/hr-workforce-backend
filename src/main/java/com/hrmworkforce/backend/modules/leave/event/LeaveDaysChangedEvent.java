package com.hrmworkforce.backend.modules.leave.event;

import java.time.LocalDate;
import java.util.UUID;

// Ngày nghỉ đã duyệt của một người trong [from, to] vừa đổi (duyệt đơn, duyệt hủy): bảng công cần tính lại.
public record LeaveDaysChangedEvent(UUID employeeId, LocalDate from, LocalDate to) {
}
