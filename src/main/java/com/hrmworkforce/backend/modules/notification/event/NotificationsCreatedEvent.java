package com.hrmworkforce.backend.modules.notification.event;

import java.util.Set;
import java.util.UUID;

/**
 * Vừa có thông báo mới cho những người này. Nghe sau commit để đẩy tín hiệu realtime (WebSocket); nội dung vẫn lấy qua
 * REST.
 */
public record NotificationsCreatedEvent(Set<UUID> recipientUserIds) {
}
