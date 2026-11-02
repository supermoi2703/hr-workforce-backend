package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.organization.entity.Department;
import com.hrmworkforce.backend.modules.organization.entity.Team;
import com.hrmworkforce.backend.modules.organization.repository.DepartmentRepository;
import com.hrmworkforce.backend.modules.organization.repository.TeamRepository;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.dto.ActiveAccount;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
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
 * Bản thật của {@link OrgQueryService}: đọc bảng tổ chức và hồ sơ nhân viên (qua {@link WorkingEmployees}), luật suy ra
 * sếp đi qua {@link ManagerResolver}. Không cache: mỗi lần gọi đọc lại (công ty ~1.000 người, ~100 team).
 * <p>
 * Trưởng đơn vị chỉ được tính khi còn hợp lệ: đang làm việc và còn thuộc chính đơn vị mình đứng đầu (người đã điều
 * chuyển đi mà chưa ai gán lại thì coi như chỗ trống).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrgQueryServiceImpl implements OrgQueryService {

    private final DepartmentRepository departmentRepository;
    private final TeamRepository teamRepository;
    private final OrgUnitLookup units;
    private final WorkingEmployees employees;
    private final UserDirectoryService userDirectory;

    @Override
    public Optional<UUID> managerOf(UUID employeeId) {
        Objects.requireNonNull(employeeId, "employeeId");
        return employees.find(employeeId).flatMap(employee -> leadership().managerOf(employee));
    }

    @Override
    public Set<UUID> subordinatesOf(UUID employeeId, boolean directOnly) {
        Objects.requireNonNull(employeeId, "employeeId");
        Optional<EmployeeSummary> me = employees.find(employeeId).filter(WorkingEmployees::isWorking);
        if (me.isEmpty()) {
            return Set.of();
        }
        Leadership leadership = leadership();
        Map<UUID, Set<UUID>> reports = new HashMap<>();
        for (EmployeeSummary candidate : candidatesManagedBy(employeeId, leadership)) {
            if (!candidate.id().equals(employeeId)) {
                leadership.managerOf(candidate).ifPresent(manager ->
                        reports.computeIfAbsent(manager, k -> new HashSet<>()).add(candidate.id()));
            }
        }
        Set<UUID> direct = reports.getOrDefault(employeeId, Set.of());
        if (directOnly) {
            return Set.copyOf(direct);
        }
        Set<UUID> all = new HashSet<>();
        Deque<UUID> pending = new ArrayDeque<>(direct);
        while (!pending.isEmpty()) {
            UUID next = pending.pop();
            if (all.add(next)) {
                pending.addAll(reports.getOrDefault(next, Set.of()));
            }
        }
        all.remove(employeeId);
        return Set.copyOf(all);
    }

    @Override
    public Optional<UUID> officeOf(UUID employeeId) {
        Objects.requireNonNull(employeeId, "employeeId");
        return employees.find(employeeId).map(EmployeeSummary::officeId);
    }

    @Override
    public Set<UUID> hrOf(UUID employeeId) {
        Objects.requireNonNull(employeeId, "employeeId");
        Optional<EmployeeSummary> employee = employees.find(employeeId);
        if (employee.isEmpty()) {
            return Set.of();
        }
        UUID officeId = employee.get().officeId();
        List<UUID> hrEmployeeIds = userDirectory.activeAccountsWithRole(RoleCodes.HR).stream()
                .map(ActiveAccount::employeeId)
                .filter(Objects::nonNull)
                .distinct()
                .toList();
        return employees.findAll(hrEmployeeIds).stream()
                .filter(WorkingEmployees::isWorking)
                .filter(hr -> Objects.equals(officeId, hr.officeId()))
                .map(EmployeeSummary::id)
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public Optional<UUID> departmentHeadOf(UUID employeeId) {
        Objects.requireNonNull(employeeId, "employeeId");
        return employees.find(employeeId)
                .map(EmployeeSummary::departmentId)
                .map(departmentId -> leadership().departmentHeads().get(departmentId));
    }

    @Override
    public Set<UUID> teamMembersOf(UUID teamId) {
        Objects.requireNonNull(teamId, "teamId");
        return employees.list(new EmployeeSearchCriteria(null, null, teamId, null, null)).stream()
                .map(EmployeeSummary::id)
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public boolean officeExists(UUID officeId) {
        return units.officeActive(Objects.requireNonNull(officeId, "officeId"));
    }

    @Override
    public boolean departmentExists(UUID departmentId) {
        return units.departmentActive(Objects.requireNonNull(departmentId, "departmentId"));
    }

    @Override
    public boolean teamExists(UUID teamId) {
        return units.teamActive(Objects.requireNonNull(teamId, "teamId"));
    }

    @Override
    public boolean positionExists(UUID positionId) {
        return units.positionActive(Objects.requireNonNull(positionId, "positionId"));
    }

    /**
     * Những người {@code employeeId} có thể quản lý (trực tiếp hoặc qua nhiều tầng): cả công ty nếu là giám đốc, còn lại
     * là thành viên các phòng / team mình đứng đầu. Chỉ người đang làm việc.
     */
    private List<EmployeeSummary> candidatesManagedBy(UUID employeeId, Leadership leadership) {
        if (employeeId.equals(leadership.directorId())) {
            return employees.list(EmployeeSearchCriteria.all());
        }
        Stream<EmployeeSearchCriteria> departments = leadership.departmentHeads().entrySet().stream()
                .filter(entry -> employeeId.equals(entry.getValue()))
                .map(entry -> new EmployeeSearchCriteria(null, entry.getKey(), null, null, null));
        Stream<EmployeeSearchCriteria> teams = leadership.teamLeads().entrySet().stream()
                .filter(entry -> employeeId.equals(entry.getValue()))
                .map(entry -> new EmployeeSearchCriteria(null, null, entry.getKey(), null, null));
        Map<UUID, EmployeeSummary> byId = new LinkedHashMap<>();
        Stream.concat(departments, teams)
                .flatMap(criteria -> employees.list(criteria).stream())
                .forEach(employee -> byId.putIfAbsent(employee.id(), employee));
        return List.copyOf(byId.values());
    }

    /** Đọc trưởng của mọi phòng / team một lần và chỉ giữ người còn hợp lệ. */
    private Leadership leadership() {
        List<Department> departments = departmentRepository.findAll();
        List<Team> teams = teamRepository.findAll();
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
        return new Leadership(Map.copyOf(departmentHeads), Map.copyOf(teamLeads), directorId);
    }

    /**
     * Trưởng còn hợp lệ của từng đơn vị.
     *
     * @param departmentHeads departments.id → employees.id trưởng phòng
     * @param teamLeads       teams.id → employees.id trưởng team
     * @param directorId      trưởng Ban Giám đốc; null nếu chưa có
     */
    private record Leadership(Map<UUID, UUID> departmentHeads, Map<UUID, UUID> teamLeads, UUID directorId) {

        Optional<UUID> managerOf(EmployeeSummary employee) {
            UUID teamLead = employee.teamId() == null ? null : teamLeads.get(employee.teamId());
            UUID departmentHead = employee.departmentId() == null ? null : departmentHeads.get(employee.departmentId());
            return ManagerResolver.resolve(employee.id(), teamLead, departmentHead, directorId);
        }
    }
}
