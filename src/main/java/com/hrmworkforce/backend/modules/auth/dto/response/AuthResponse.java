package com.hrmworkforce.backend.modules.auth.dto.response;

/**
 * Response của login/refresh. Refresh token KHÔNG nằm ở đây (chỉ đi qua cookie HttpOnly).
 *
 * @param expiresIn số giây access token còn hiệu lực
 */
public record AuthResponse(
        String accessToken,
        String tokenType,
        long expiresIn,
        MeResponse user
) {
}
