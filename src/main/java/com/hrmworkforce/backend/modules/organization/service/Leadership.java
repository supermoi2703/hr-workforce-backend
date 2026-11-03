package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.organization.entity.Department;
import com.hrmworkforce.backend.modules.organization.entity.Team;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Trưởng <b>còn hợp lệ</b> của từng đơn vị, đọc một lần cho cả công ty (README mục 3, quy tắc 4): trưởng phải đang làm
 * việc và còn thuộc chính đơn vị mình đứng đầu, nếu không thì coi như chỗ trống. Dùng chung cho
 * {@link OrgQueryServiceImpl} và cây tổ chức ({@link OrgChartService}) để hai nơi hiểu "trưởng" giống nhau.
 *
 * @param departmentHeads departments.id → employees.id trưởng phòng
 * @param teamLeads       teams.id → employees.id trưởng team
 * @param directorId      trưởng Ban Giám đốc; null nếu chưa có
 * @param profiles        hồ sơ của những người có trong hai map trên (để hiển thị tên)
 */
record Leadership(Map<UUID, UUID> departmentHeads, Map<UUID, UUID> teamLeads, UUID directorId,
                  Map<UUID, EmployeeSummary> profiles) {

    /**
     * @param departments mọi phòng ban (kể cả đã ngừng dùng)
     * @param teams       mọi team (kể cả đã ngừng dùng)
     */
    static Leadership read(List<Department> departments, List<Team> teams, WorkingEmployees employees) {
        Set<UUID> headIds = Stream.concat(
                        departments.stream().map(Department::getHeadEmployeeId),
                        teams.stream().map(Team::getLeadEmployeeId))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<UUID, EmployeeSummary> heads = employees.findAll(headIds).stream()
                .filter(WorkingEmployees::isWorking)
                .collect(Collectors.toMap(EmployeeSummary::id, Function.identity()));

        Map<UUID, UUID> departmentHeads = new HashMap<>();
        for (Department department : departments) {
            EmployeeSummary head = heads.get(department.getHeadEmployeeId());
            if (head != null && department.getId().equals(head.departmentId())) {
                departmentHeads.put(department.getId(), head.id());
            }
        }
        Map<UUID, UUID> teamLeads = new HashMap<>();
        for (Team team : teams) {
            EmployeeSummary lead = heads.get(team.getLeadEmployeeId());
            if (lead != null && team.getId().equals(lead.teamId())) {
                teamLeads.put(team.getId(), lead.id());
            }
        }
        UUID directorId = departments.stream()
                .filter(Department::isExecutive)
                .findFirst()
                .map(executive -> departmentHeads.get(executive.getId()))
                .orElse(null);
        Map<UUID, EmployeeSummary> profiles = Stream.concat(
                        departmentHeads.values().stream(), teamLeads.values().stream())
                .distinct()
                .collect(Collectors.toUnmodifiableMap(Function.identity(), heads::get));
        return new Leadership(Map.copyOf(departmentHeads), Map.copyOf(teamLeads), directorId, profiles);
    }

    /** Sếp trực tiếp theo {@link ManagerResolver}. */
    Optional<UUID> managerOf(EmployeeSummary employee) {
        UUID teamLead = employee.teamId() == null ? null : teamLeads.get(employee.teamId());
        UUID departmentHead = employee.departmentId() == null ? null : departmentHeads.get(employee.departmentId());
        return ManagerResolver.resolve(employee.id(), teamLead, departmentHead, directorId);
    }

    /** Trưởng phòng hợp lệ của phòng; rỗng nếu chỗ trống. */
    Optional<EmployeeSummary> departmentHead(UUID departmentId) {
        return Optional.ofNullable(departmentHeads.get(Objects.requireNonNull(departmentId, "departmentId")))
                .map(profiles::get);
    }

    /** Trưởng team hợp lệ của team; rỗng nếu chỗ trống. */
    Optional<EmployeeSummary> teamLead(UUID teamId) {
        return Optional.ofNullable(teamLeads.get(Objects.requireNonNull(teamId, "teamId"))).map(profiles::get);
    }

    /** Người này đang là trưởng hợp lệ của phòng mình (giám đốc là trưởng Ban Giám đốc). */
    boolean isDepartmentHead(EmployeeSummary employee) {
        return employee.departmentId() != null && employee.id().equals(departmentHeads.get(employee.departmentId()));
    }

    /** Người này đang là trưởng hợp lệ của team mình. */
    boolean isTeamLead(EmployeeSummary employee) {
        return employee.teamId() != null && employee.id().equals(teamLeads.get(employee.teamId()));
    }
}
