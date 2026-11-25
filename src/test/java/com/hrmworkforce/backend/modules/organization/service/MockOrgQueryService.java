package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.organization.service.OrgMockData.Department;
import com.hrmworkforce.backend.modules.organization.service.OrgMockData.Employee;
import com.hrmworkforce.backend.modules.organization.service.OrgMockData.Team;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Bản giả của {@link OrgQueryService} cho unit test: đọc công ty mẫu {@link OrgMockData} trong bộ nhớ, không đọc
 * database. Dùng bằng {@code new MockOrgQueryService()}; <b>không</b> phải Spring bean (bản thật là
 * {@link OrgQueryServiceImpl}). Luật suy ra sếp đi qua {@link ManagerResolver}, dùng chung với bản thật.
 * <p>
 * Công ty mẫu không có Ban Giám đốc, nên trưởng phòng không có sếp.
 */
public class MockOrgQueryService implements OrgQueryService {

    private final Map<UUID, Employee> employees;
    private final Map<UUID, Team> teams;
    private final Map<UUID, Department> departments;
    private final Set<UUID> offices;
    private final Set<UUID> positions;
    private final Map<UUID, Set<UUID>> directReports;

    public MockOrgQueryService() {
        employees = indexById(OrgMockData.EMPLOYEES, Employee::id);
        teams = indexById(OrgMockData.TEAMS, Team::id);
        departments = indexById(OrgMockData.DEPARTMENTS, Department::id);
        offices = Set.copyOf(OrgMockData.OFFICES);
        positions = Set.copyOf(OrgMockData.POSITIONS);
        directReports = buildDirectReports();
    }

    @Override
    public Optional<UUID> managerOf(UUID employeeId) {
        Objects.requireNonNull(employeeId, "employeeId");
        Employee employee = employees.get(employeeId);
        if (employee == null) {
            return Optional.empty();
        }
        return ManagerResolver.resolve(employeeId, activeTeamLeadOf(employee), activeDepartmentHeadOf(employee), null);
    }

    @Override
    public Set<UUID> subordinatesOf(UUID employeeId, boolean directOnly) {
        Objects.requireNonNull(employeeId, "employeeId");
        Set<UUID> direct = directReports.getOrDefault(employeeId, Set.of());
        if (directOnly) {
            return direct;
        }
        Set<UUID> all = new HashSet<>();
        Deque<UUID> pending = new ArrayDeque<>(direct);
        while (!pending.isEmpty()) {
            UUID next = pending.pop();
            if (all.add(next)) {
                pending.addAll(directReports.getOrDefault(next, Set.of()));
            }
        }
        return Set.copyOf(all);
    }

    @Override
    public Optional<UUID> officeOf(UUID employeeId) {
        Objects.requireNonNull(employeeId, "employeeId");
        return Optional.ofNullable(employees.get(employeeId)).map(Employee::officeId);
    }

    @Override
    public Set<UUID> hrOf(UUID employeeId) {
        Objects.requireNonNull(employeeId, "employeeId");
        Employee employee = employees.get(employeeId);
        if (employee == null) {
            return Set.of();
        }
        return employees.values().stream()
                .filter(e -> e.active() && e.hr() && e.officeId().equals(employee.officeId()))
                .map(Employee::id)
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public Optional<UUID> departmentHeadOf(UUID employeeId) {
        Objects.requireNonNull(employeeId, "employeeId");
        return Optional.ofNullable(employees.get(employeeId)).map(this::activeDepartmentHeadOf);
    }

    @Override
    public Optional<UUID> headOfDepartment(UUID departmentId) {
        throw new UnsupportedOperationException("Not in the mock company; test against OrgQueryServiceImpl");
    }

    @Override
    public Set<UUID> departmentsHeadedBy(UUID employeeId) {
        throw new UnsupportedOperationException("Not in the mock company; test against OrgQueryServiceImpl");
    }

    /** Công ty mẫu không có Ban Giám đốc. */
    @Override
    public Optional<UUID> directorId() {
        return Optional.empty();
    }

    @Override
    public Map<UUID, OrgUnitRefResponse> departmentRefs(Collection<UUID> departmentIds) {
        throw new UnsupportedOperationException("Not in the mock company; test against OrgQueryServiceImpl");
    }

    @Override
    public Map<UUID, OrgUnitRefResponse> officeRefs(Collection<UUID> officeIds) {
        throw new UnsupportedOperationException("Not in the mock company; test against OrgQueryServiceImpl");
    }

    @Override
    public Map<UUID, OrgUnitRefResponse> teamRefs(Collection<UUID> teamIds) {
        throw new UnsupportedOperationException("Not in the mock company; test against OrgQueryServiceImpl");
    }

    @Override
    public Set<UUID> teamMembersOf(UUID teamId) {
        Objects.requireNonNull(teamId, "teamId");
        return employees.values().stream()
                .filter(e -> e.active() && teamId.equals(e.teamId()))
                .map(Employee::id)
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public boolean officeExists(UUID officeId) {
        return offices.contains(Objects.requireNonNull(officeId, "officeId"));
    }

    @Override
    public boolean departmentExists(UUID departmentId) {
        return departments.containsKey(Objects.requireNonNull(departmentId, "departmentId"));
    }

    @Override
    public boolean teamExists(UUID teamId) {
        return teams.containsKey(Objects.requireNonNull(teamId, "teamId"));
    }

    @Override
    public boolean positionExists(UUID positionId) {
        return positions.contains(Objects.requireNonNull(positionId, "positionId"));
    }

    /** Trưởng team còn làm việc của nhân viên; {@code null} nếu không có team, team trống hoặc trưởng team đã nghỉ. */
    private UUID activeTeamLeadOf(Employee employee) {
        Team team = employee.teamId() == null ? null : teams.get(employee.teamId());
        return team == null ? null : activeOrNull(team.leadId());
    }

    /** Trưởng phòng còn làm việc; {@code null} nếu phòng chưa có trưởng hoặc trưởng phòng đã nghỉ. */
    private UUID activeDepartmentHeadOf(Employee employee) {
        Department department = departments.get(employee.departmentId());
        return department == null ? null : activeOrNull(department.headId());
    }

    private UUID activeOrNull(UUID employeeId) {
        Employee employee = employeeId == null ? null : employees.get(employeeId);
        return employee != null && employee.active() ? employeeId : null;
    }

    private Map<UUID, Set<UUID>> buildDirectReports() {
        Map<UUID, Set<UUID>> reports = new HashMap<>();
        employees.values().stream()
                .filter(Employee::active)
                .forEach(e -> managerOf(e.id())
                        .ifPresent(manager -> reports.computeIfAbsent(manager, k -> new HashSet<>()).add(e.id())));
        return reports.entrySet().stream()
                .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, entry -> Set.copyOf(entry.getValue())));
    }

    private static <T> Map<UUID, T> indexById(Iterable<T> items, Function<T, UUID> idOf) {
        Map<UUID, T> index = new HashMap<>();
        items.forEach(item -> index.put(idOf.apply(item), item));
        return Map.copyOf(index);
    }

    @Override
    public List<OrgUnitRefResponse> activeOffices() {
        return List.of();
    }
}
