package com.hrmworkforce.backend.modules.auth.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Mật khẩu vừa được đổi / đặt lại. Xử lý SAU KHI COMMIT để gửi email thông báo cho chủ tài khoản.
 */
public record PasswordChangedEvent(UUID userId, String email, String displayName, Instant changedAt, String ipAddress) {
}
