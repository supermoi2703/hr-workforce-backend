package com.hrmworkforce.backend.modules.user.dto;

import com.hrmworkforce.backend.modules.user.enums.UserStatus;

import java.util.Set;
import java.util.UUID;

/**
 * Ảnh chụp tài khoản dùng nội bộ cho module auth (đăng nhập, refresh).
 * Có chứa passwordHash nên KHÔNG bao giờ trả ra API.
 */
public record UserAccount(
        UUID id,
        String email,
        String displayName,
        String passwordHash,
        UserStatus status,
        Set<String> roles,
        int tokenVersion
) {

    public boolean hasPassword() {
        return passwordHash != null && !passwordHash.isBlank();
    }

    @Override
    public String toString() {
        return "UserAccount[id=" + id + ", email=" + email + ", status=" + status + "]";
    }
}
