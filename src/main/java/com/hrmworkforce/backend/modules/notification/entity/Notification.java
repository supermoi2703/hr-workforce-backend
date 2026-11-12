package com.hrmworkforce.backend.modules.notification.entity;

import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.UUID;

/**
 * Một thông báo của một người. Chỉ đọc qua JPA: ghi bằng câu lệnh trong {@code NotificationRepository} (insert bỏ qua
 * trùng {@code dedup_key}, đánh dấu đã đọc hàng loạt), nên không có setter.
 */
@Getter
@Entity
@Table(name = "notifications")
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Notification {

    @Id
    @Column(name = "id", nullable = false, updatable = false)
    private UUID id;

    @Column(name = "recipient_user_id", nullable = false, updatable = false)
    private UUID recipientUserId;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 50, updatable = false)
    private NotificationType type;

    /** JSON object (đọc jsonb ra String). */
    @Column(name = "params", nullable = false, columnDefinition = "jsonb", insertable = false, updatable = false)
    private String params;

    @Column(name = "link", length = 300, updatable = false)
    private String link;

    @Column(name = "dedup_key", length = 150, updatable = false)
    private String dedupKey;

    @Column(name = "read_at")
    private Instant readAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
