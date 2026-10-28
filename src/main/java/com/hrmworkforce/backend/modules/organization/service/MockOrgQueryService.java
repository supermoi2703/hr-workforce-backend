package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.modules.organization.service.OrgMockData.Department;
import com.hrmworkforce.backend.modules.organization.service.OrgMockData.Employee;
import com.hrmworkforce.backend.modules.organization.service.OrgMockData.Team;
import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Bản giả lập của {@link OrgQueryService}: đọc công ty mẫu {@link OrgMockData} trong bộ nhớ, không đọc database.
 * Áp dụng đúng các quy tắc của interface (luật suy ra sếp đi qua {@link ManagerResolver}, dùng chung với bản
 * thật). Bị thay bằng bản thật ở việc 1.3; khi đó lớp này chuyển sang {@code src/test} hoặc bị xóa.
 * <p>
 * Ngoại lệ: các hàm {@code *Exists} trả {@code true} cho id của công ty mẫu <b>hoặc</b> đơn vị đang dùng trong bảng
 * thật ({@link OrgUnitLookup}), để đơn vị HR tạo qua API {@code /api/offices}, ... được công nhận ngay, không phải chờ
 * bản thật.
 */
@Slf4j
@Service
public class MockOrgQueryService implements OrgQueryService {

    private final Map<UUID, Employee> employees;
    private final Map<UUID, Team> teams;
    private final Map<UUID, Department> departments;
    private final Set<UUID> offices;
    private final Set<UUID> positions;
    private final Map<UUID, Set<UUID>> directReports;
    /** null khi unit test tự {@code new}: khi đó chỉ biết công ty mẫu. */
    private final OrgUnitLookup units;

    /** Cho unit test: chỉ công ty mẫu, không đọc database. */
    public MockOrgQueryService() {
        this(null);
    }

    @Autowired
    public MockOrgQueryService(OrgUnitLookup units) {
        this.units = units;
        employees = indexById(OrgMockData.EMPLOYEES, Employee::id);
        teams = indexById(OrgMockData.TEAMS, Team::id);
        departments = indexById(OrgMockData.DEPARTMENTS, Department::id);
        offices = Set.copyOf(OrgMockData.OFFICES);
        positions = Set.copyOf(OrgMockData.POSITIONS);
        directReports = buildDirectReports();
    }

    /** Nhắc khi ứng dụng khởi động là đang chạy bản giả lập (không chạy khi test tự {@code new}). */
    @PostConstruct
    void warnMockInUse() {
        log.warn("OrgQueryService is the in-memory MOCK (fixed sample company); the real implementation comes with task 1.3");
    }

    @Override
    public Optional<UUID> managerOf(UUID employeeId) {
        Objects.requireNonNull(employeeId, "employeeId");
        Employee employee = employees.get(employeeId);
        if (employee == null) {
            return Optional.empty();
        }
        return ManagerResolver.resolve(employeeId, activeTeamLeadOf(employee), activeDepartmentHeadOf(employee));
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
    public Set<UUID> teamMembersOf(UUID teamId) {
        Objects.requireNonNull(teamId, "teamId");
        return employees.values().stream()
                .filter(e -> e.active() && teamId.equals(e.teamId()))
                .map(Employee::id)
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public boolean officeExists(UUID officeId) {
        return offices.contains(Objects.requireNonNull(officeId, "officeId"))
                || units != null && units.officeActive(officeId);
    }

    @Override
    public boolean departmentExists(UUID departmentId) {
        return departments.containsKey(Objects.requireNonNull(departmentId, "departmentId"))
                || units != null && units.departmentActive(departmentId);
    }

    @Override
    public boolean teamExists(UUID teamId) {
        return teams.containsKey(Objects.requireNonNull(teamId, "teamId"))
                || units != null && units.teamActive(teamId);
    }

    @Override
    public boolean positionExists(UUID positionId) {
        return positions.contains(Objects.requireNonNull(positionId, "positionId"))
                || units != null && units.positionActive(positionId);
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
}
