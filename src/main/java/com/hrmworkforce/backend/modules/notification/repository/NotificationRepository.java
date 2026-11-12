package com.hrmworkforce.backend.modules.notification.repository;

import com.hrmworkforce.backend.modules.notification.entity.Notification;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.UUID;

public interface NotificationRepository extends JpaRepository<Notification, UUID> {

    /**
     * Thêm một thông báo; trùng {@code (recipient_user_id, dedup_key)} thì bỏ qua (dedup_key null thì không bao giờ
     * trùng). Trả về số dòng đã thêm (0 hoặc 1).
     */
    @Modifying
    @Query(value = """
            INSERT INTO notifications (recipient_user_id, type, params, link, dedup_key, created_at)
            VALUES (:recipient, :type, CAST(:params AS jsonb), :link, :dedupKey, :createdAt)
            ON CONFLICT (recipient_user_id, dedup_key) WHERE dedup_key IS NOT NULL DO NOTHING
            """, nativeQuery = true)
    int insertIgnoringDuplicate(@Param("recipient") UUID recipientUserId, @Param("type") String type,
                                @Param("params") String params, @Param("link") String link,
                                @Param("dedupKey") String dedupKey, @Param("createdAt") Instant createdAt);

    Page<Notification> findByRecipientUserId(UUID recipientUserId, Pageable pageable);

    Page<Notification> findByRecipientUserIdAndReadAtIsNull(UUID recipientUserId, Pageable pageable);

    long countByRecipientUserIdAndReadAtIsNull(UUID recipientUserId);

    @Modifying
    @Query("""
            UPDATE Notification n SET n.readAt = :readAt
            WHERE n.id = :id AND n.recipientUserId = :recipient AND n.readAt IS NULL
            """)
    int markRead(@Param("id") UUID id, @Param("recipient") UUID recipientUserId, @Param("readAt") Instant readAt);

    @Modifying
    @Query("UPDATE Notification n SET n.readAt = :readAt WHERE n.recipientUserId = :recipient AND n.readAt IS NULL")
    int markAllRead(@Param("recipient") UUID recipientUserId, @Param("readAt") Instant readAt);

    boolean existsByIdAndRecipientUserId(UUID id, UUID recipientUserId);

    /** Xóa theo lô thông báo đã đọc trước {@code cutoff} (job dọn). */
    @Modifying
    @Query(value = """
            DELETE FROM notifications WHERE id IN (
                SELECT id FROM notifications WHERE read_at < :cutoff LIMIT :batchSize)
            """, nativeQuery = true)
    int deleteReadBefore(@Param("cutoff") Instant cutoff, @Param("batchSize") int batchSize);
}
