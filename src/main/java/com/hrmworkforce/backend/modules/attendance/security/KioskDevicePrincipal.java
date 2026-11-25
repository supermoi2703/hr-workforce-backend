package com.hrmworkforce.backend.modules.attendance.security;

import java.util.UUID;

// Phiên ghép được định danh bằng version để không dùng lại xác nhận từ token trước.
public record KioskDevicePrincipal(UUID deviceId, UUID officeId, long version) {
}
