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
        String googleSub,
        UUID employeeId
) {

    public boolean hasPassword() {
        return passwordHash != null && !passwordHash.isBlank();
    }

    /** Đã liên kết với một tài khoản Google (google_sub). */
    public boolean hasGoogleLinked() {
        return googleSub != null && !googleSub.isBlank();
    }

    @Override
    public String toString() {
        return "UserAccount[id=" + id + ", email=" + email + ", status=" + status + "]";
    }
}
