package com.hrmworkforce.backend.modules.organization.dto.response;

import java.util.UUID;

/**
 * Tham chiếu gọn tới một đơn vị (văn phòng, phòng ban, team) hoặc chức vụ.
 */
public record OrgUnitRefResponse(
        UUID id,
        String code,
        String name
) {
}
