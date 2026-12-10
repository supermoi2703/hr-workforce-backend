package com.hrmworkforce.backend.modules.worklog.event;

import java.time.LocalDate;
import java.util.UUID;

// Người quản lý việc vừa xoá một dòng log của người khác. Báo người log sau commit (WorklogListeners).
public record WorklogDeletedEvent(UUID employeeId, String taskKey, LocalDate workDate, int minutes,
                                  String deletedByName) {
}
