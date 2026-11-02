package com.hrmworkforce.backend.modules.organization.dto.response;

import com.hrmworkforce.backend.modules.organization.enums.MinWageRegion;

import java.util.UUID;

/**
 * @param active false = đã ngừng dùng
 */
public record OfficeResponse(
        UUID id,
        String code,
        String name,
        String city,
        String address,
        String timezone,
        MinWageRegion minWageRegion,
        boolean active
) {
}
