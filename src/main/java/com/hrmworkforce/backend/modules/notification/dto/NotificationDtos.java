package com.hrmworkforce.backend.modules.notification.dto;

import com.hrmworkforce.backend.modules.notification.enums.NotificationType;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public final class NotificationDtos {

    private NotificationDtos() {
    }

    @Schema(description = "Một thông báo. Frontend ghép câu từ type + params theo ngôn ngữ người xem")
    public record NotificationResponse(
            UUID id,
            NotificationType type,
            @Schema(description = "Tham số của câu thông báo, khác nhau theo type (README module notification mục 2)")
            Map<String, Object> params,
            @Schema(description = "Đường dẫn trong frontend khi bấm vào; null = không bấm được")
            String link,
            @Schema(description = "null = chưa đọc")
            Instant readAt,
            Instant createdAt
    ) {
    }

    public record UnreadCountResponse(long count) {
    }
}
