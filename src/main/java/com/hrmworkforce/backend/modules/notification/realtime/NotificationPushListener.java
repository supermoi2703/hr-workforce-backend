package com.hrmworkforce.backend.modules.notification.realtime;

import com.hrmworkforce.backend.modules.notification.event.NotificationsCreatedEvent;
import com.hrmworkforce.backend.modules.notification.service.NotificationQueryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.messaging.simp.user.SimpUserRegistry;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Map;
import java.util.UUID;

/**
 * Sau khi thông báo đã lưu (commit), đẩy tín hiệu {@code {unreadCount}} tới kênh của từng người nhận. Không ai đang nối
 * thì tin bị bỏ, không sao: lần mở chuông sau frontend vẫn tải lại qua REST. Lỗi chỉ ghi log.
 *
 * <p>Chỉ đếm và đẩy cho người <b>đang có phiên WebSocket</b> ({@link SimpUserRegistry}): bài bảng tin toàn công ty
 * có khoảng 1.000 người nhận, đếm cho cả người offline thành 1.000 truy vấn ngay trong request đăng bài.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotificationPushListener {

    static final String DESTINATION = "/queue/notifications";

    private final SimpMessagingTemplate messagingTemplate;
    private final NotificationQueryService queryService;
    private final SimpUserRegistry userRegistry;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onCreated(NotificationsCreatedEvent event) {
        for (UUID userId : event.recipientUserIds()) {
            if (userRegistry.getUser(userId.toString()) == null) {
                continue; // không nối: lần mở chuông sau tải lại qua REST
            }
            try {
                messagingTemplate.convertAndSendToUser(userId.toString(), DESTINATION,
                        Map.of("unreadCount", queryService.unreadCountOf(userId)));
            } catch (RuntimeException e) {
                log.warn("Could not push notification signal to user {}", userId, e);
            }
        }
    }
}
