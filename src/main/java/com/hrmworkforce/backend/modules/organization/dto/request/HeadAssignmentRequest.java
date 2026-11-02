package com.hrmworkforce.backend.modules.organization.dto.request;

import java.util.UUID;

/**
 * Gán trưởng phòng / trưởng team.
 *
 * @param employeeId employees.id của người được gán: phải đang làm việc (ACTIVE) và thuộc đúng đơn vị đó.
 *                   null = bỏ trống
 */
public record HeadAssignmentRequest(UUID employeeId) {
}
