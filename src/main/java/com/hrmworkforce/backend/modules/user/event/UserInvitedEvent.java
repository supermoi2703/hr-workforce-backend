package com.hrmworkforce.backend.modules.user.event;

import java.util.UUID;

/**
 * Phát ra khi HR/Admin tạo tài khoản mới (PENDING). Module auth lắng nghe SAU KHI COMMIT để sinh OTP và gửi
 * email kích hoạt (không gửi mail cho tài khoản mà transaction tạo ra bị rollback).
 */
public record UserInvitedEvent(UUID userId) {
}
