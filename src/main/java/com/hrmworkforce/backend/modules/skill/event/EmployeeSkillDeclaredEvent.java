package com.hrmworkforce.backend.modules.skill.event;

import java.util.UUID;

/**
 * Nhân viên vừa khai một kỹ năng mới, hoặc đổi mức làm xác nhận cũ bị xóa: kỹ năng đang chờ quản lý xác nhận.
 * Phát trong transaction của lời khai. Chưa ai nghe; dành cho thông báo (1.7) báo quản lý.
 *
 * @param employeeId employees.id của người khai
 * @param level      mức tự khai
 */
public record EmployeeSkillDeclaredEvent(UUID employeeId, UUID skillId, String skillCode, int level) {
}
