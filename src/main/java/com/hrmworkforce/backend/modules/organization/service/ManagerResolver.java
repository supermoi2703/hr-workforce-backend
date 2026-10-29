package com.hrmworkforce.backend.modules.organization.service;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Luật suy ra quản lý trực tiếp, viết một lần và dùng chung cho bản thật {@link OrgQueryServiceImpl} lẫn bản giả lập
 * trong test, để hai bản không hiểu luật khác nhau.
 * <p>
 * Chuỗi: thành viên team → trưởng team → trưởng phòng → giám đốc (trưởng Ban Giám đốc) → không có. Cấp nào trống thì
 * lên cấp kế tiếp.
 */
final class ManagerResolver {

    private ManagerResolver() {
    }

    /**
     * @param employeeId       nhân viên cần tìm sếp
     * @param teamLeadId       trưởng team của nhân viên; {@code null} nếu không thuộc team, team chưa có trưởng
     *                         hoặc trưởng team không còn hợp lệ (đã nghỉ việc, không còn thuộc team)
     * @param departmentHeadId trưởng phòng của nhân viên; {@code null} nếu phòng chưa có trưởng hoặc trưởng phòng không
     *                         còn hợp lệ
     * @param directorId       giám đốc: trưởng của phòng Ban Giám đốc; {@code null} nếu công ty chưa đánh dấu Ban Giám
     *                         đốc hoặc chưa có giám đốc
     */
    static Optional<UUID> resolve(UUID employeeId, UUID teamLeadId, UUID departmentHeadId, UUID directorId) {
        Objects.requireNonNull(employeeId, "employeeId");
        if (employeeId.equals(directorId)) {
            return Optional.empty();
        }
        if (employeeId.equals(departmentHeadId)) {
            return Optional.ofNullable(directorId);
        }
        if (teamLeadId != null && !employeeId.equals(teamLeadId)) {
            return Optional.of(teamLeadId);
        }
        return Optional.ofNullable(departmentHeadId != null ? departmentHeadId : directorId);
    }
}
