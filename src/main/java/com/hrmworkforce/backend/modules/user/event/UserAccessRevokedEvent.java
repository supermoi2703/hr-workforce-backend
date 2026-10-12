package com.hrmworkforce.backend.modules.user.event;

import java.util.UUID;

/**
 * Phát ra khi tài khoản bị khóa / vô hiệu hóa. Module auth lắng nghe để thu hồi mọi phiên đăng nhập.
 * Dùng event thay vì gọi thẳng service của auth: auth đã phụ thuộc user, tránh phụ thuộc vòng tròn.
 * Listener chạy đồng bộ trong cùng transaction.
 */
public record UserAccessRevokedEvent(UUID userId) {
}
