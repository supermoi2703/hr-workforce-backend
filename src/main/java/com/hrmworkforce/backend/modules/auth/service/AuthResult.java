package com.hrmworkforce.backend.modules.auth.service;

import com.hrmworkforce.backend.modules.auth.dto.response.AuthResponse;

/**
 * Kết quả login/refresh: body trả cho client + refresh token gốc để controller đặt vào cookie.
 */
public record AuthResult(AuthResponse response, String rawRefreshToken) {

    @Override
    public String toString() {
        return "AuthResult[user=" + response.user().id() + "]";
    }
}
