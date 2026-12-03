package com.hrmworkforce.backend.modules.project.event;

import java.util.UUID;

/*
 Việc của dự án vừa đổi (tạo, đổi trạng thái, giao người...). Chỉ là tín hiệu để đẩy "tải lại bảng" qua WebSocket,
 không mang dữ liệu việc. Phát từ TaskEventRecorder, nơi mọi thay đổi việc đều đi qua.
 */
public record TaskBoardChangedEvent(UUID projectId) {
}
