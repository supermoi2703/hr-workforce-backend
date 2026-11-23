package com.hrmworkforce.backend.modules.overtime.event;

import com.hrmworkforce.backend.modules.notification.enums.NotificationType;

import java.util.List;
import java.util.Map;
import java.util.UUID;

// Thông báo cần gửi sau khi giao dịch commit (chỉ người liên quan). Gửi bởi OvertimeNotificationListener.
public record OvertimeNoticeEvent(NotificationType type, List<UUID> employeeIds, Map<String, Object> params,
                                  String link) {
}
