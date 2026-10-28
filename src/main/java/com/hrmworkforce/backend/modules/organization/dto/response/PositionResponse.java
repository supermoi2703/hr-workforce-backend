package com.hrmworkforce.backend.modules.organization.dto.response;

import java.util.UUID;

/**
 * @param active false = đã ngừng dùng
 */
public record PositionResponse(
        UUID id,
        String code,
        String name,
        boolean active
) {
}
