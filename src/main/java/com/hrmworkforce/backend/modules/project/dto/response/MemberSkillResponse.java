package com.hrmworkforce.backend.modules.project.dto.response;

import java.util.UUID;

/**
 * Một kỹ năng của thành viên dự án, cho người điều phối xem ở tab Thành viên.
 *
 * @param level     mức hiệu lực 1–5 (đã chốt nếu có, không thì tự khai)
 * @param confirmed false = mức tự khai, chưa được quản lý xác nhận
 */
public record MemberSkillResponse(UUID skillId, String name, int level, boolean confirmed) {
}
