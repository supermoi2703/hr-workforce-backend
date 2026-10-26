package com.hrmworkforce.backend.modules.organization.service;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Luật suy ra quản lý trực tiếp, viết một lần và dùng chung cho bản giả lập lẫn bản thật của
 * {@link OrgQueryService}, để hai bản không hiểu luật khác nhau.
 */
final class ManagerResolver {

    private ManagerResolver() {
    }

    /**
     * @param employeeId       nhân viên cần tìm sếp
     * @param teamLeadId       trưởng team của nhân viên; {@code null} nếu không thuộc team, team chưa có trưởng
     *                         hoặc trưởng team đã nghỉ việc
     * @param departmentHeadId trưởng phòng của nhân viên; {@code null} nếu phòng chưa có trưởng hoặc trưởng phòng
     *                         đã nghỉ việc
     */
    static Optional<UUID> resolve(UUID employeeId, UUID teamLeadId, UUID departmentHeadId) {
        Objects.requireNonNull(employeeId, "employeeId");
        if (employeeId.equals(departmentHeadId)) {
            return Optional.empty();
        }
        if (teamLeadId != null && !employeeId.equals(teamLeadId)) {
            return Optional.of(teamLeadId);
        }
        return Optional.ofNullable(departmentHeadId);
    }
}
