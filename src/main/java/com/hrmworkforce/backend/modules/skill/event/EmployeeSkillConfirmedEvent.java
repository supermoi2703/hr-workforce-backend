package com.hrmworkforce.backend.modules.skill.event;

import java.util.UUID;

/**
 * Quản lý / HR vừa xác nhận, chốt mức khác hoặc thêm hộ một kỹ năng. Phát trong transaction của lần xác nhận. Chưa ai
 * nghe; dành cho thông báo (1.7) báo nhân viên, nhất là khi mức chốt khác mức tự khai.
 *
 * @param employeeId            employees.id của người được xác nhận
 * @param selfLevel             mức tự khai; null = quản lý thêm hộ
 * @param confirmedLevel        mức vừa chốt
 * @param confirmedByEmployeeId người xác nhận; null nếu là Admin chưa gắn hồ sơ
 * @param note                  ghi chú của người xác nhận; có thể null
 */
public record EmployeeSkillConfirmedEvent(UUID employeeId, UUID skillId, String skillCode, Integer selfLevel,
                                          int confirmedLevel, UUID confirmedByEmployeeId, String note) {
}
