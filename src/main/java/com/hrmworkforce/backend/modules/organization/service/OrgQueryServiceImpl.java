package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.organization.repository.DepartmentRepository;
import com.hrmworkforce.backend.modules.organization.repository.OfficeRepository;
import com.hrmworkforce.backend.modules.organization.repository.TeamRepository;
import com.hrmworkforce.backend.modules.user.constant.RoleCodes;
import com.hrmworkforce.backend.modules.user.dto.ActiveAccount;
import com.hrmworkforce.backend.modules.user.service.UserDirectoryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.ArrayDeque;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Comparator;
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
 * sếp đi qua {@link ManagerResolver}. Không cache giữa các request; riêng trong một request GET, bộ trưởng đơn vị chỉ
 * đọc một lần (xem {@link #leadership()}).
 * <p>
 * Trưởng đơn vị chỉ được tính khi còn hợp lệ ({@link Leadership}): đang làm việc và còn thuộc chính đơn vị mình đứng
 * đầu (người đã điều chuyển đi mà chưa ai gán lại thì coi như chỗ trống).
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrgQueryServiceImpl implements OrgQueryService {

    private static final String LEADERSHIP_ATTRIBUTE = OrgQueryServiceImpl.class.getName() + ".leadership";

    private final DepartmentRepository departmentRepository;
    private final TeamRepository teamRepository;
    private final OfficeRepository officeRepository;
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
    public Optional<UUID> headOfDepartment(UUID departmentId) {
        Objects.requireNonNull(departmentId, "departmentId");
        return Optional.ofNullable(leadership().departmentHeads().get(departmentId));
    }

    @Override
    public Set<UUID> departmentsHeadedBy(UUID employeeId) {
        Objects.requireNonNull(employeeId, "employeeId");
        return leadership().departmentHeads().entrySet().stream()
                .filter(entry -> employeeId.equals(entry.getValue()))
                .map(Map.Entry::getKey)
                .collect(Collectors.toUnmodifiableSet());
    }

    @Override
    public Optional<UUID> directorId() {
        return Optional.ofNullable(leadership().directorId());
    }

    @Override
    public Map<UUID, OrgUnitRefResponse> departmentRefs(Collection<UUID> departmentIds) {
        return departmentRepository.findAllById(departmentIds).stream()
                .map(unit -> new OrgUnitRefResponse(unit.getId(), unit.getCode(), unit.getName()))
                .collect(Collectors.toUnmodifiableMap(OrgUnitRefResponse::id, Function.identity()));
    }

    @Override
    public Map<UUID, OrgUnitRefResponse> teamRefs(Collection<UUID> teamIds) {
        return teamRepository.findAllById(teamIds).stream()
                .map(unit -> new OrgUnitRefResponse(unit.getId(), unit.getCode(), unit.getName()))
                .collect(Collectors.toUnmodifiableMap(OrgUnitRefResponse::id, Function.identity()));
    }

    @Override
    public Map<UUID, OrgUnitRefResponse> officeRefs(Collection<UUID> officeIds) {
        return officeRepository.findAllById(officeIds).stream()
                .map(unit -> new OrgUnitRefResponse(unit.getId(), unit.getCode(), unit.getName()))
                .collect(Collectors.toUnmodifiableMap(OrgUnitRefResponse::id, Function.identity()));
    }

    @Override
    public List<OrgUnitRefResponse> activeOffices() {
        return officeRepository.findAllByActiveOrderByCodeAsc(true).stream()
                .map(unit -> new OrgUnitRefResponse(unit.getId(), unit.getCode(), unit.getName()))
                .sorted(Comparator.comparing(OrgUnitRefResponse::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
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
    /*
     * Một request GET gọi leadership() nhiều lần (kiểm quyền dự án gọi directorId() rồi departmentsHeadedBy()), mỗi lần
     * là 3 truy vấn. Trong request GET không có ai ghi, nên đọc một lần rồi dùng lại. Request khác GET và code ngoài
     * request (job, @Async) vẫn đọc lại mỗi lần để không thấy dữ liệu cũ sau khi chính request đó vừa sửa tổ chức.
     */
    private Leadership leadership() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes request)
                || !"GET".equals(request.getRequest().getMethod())) {
            return readLeadership();
        }
        Object cached = request.getAttribute(LEADERSHIP_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        if (cached instanceof Leadership leadership) {
            return leadership;
        }
        Leadership leadership = readLeadership();
        request.setAttribute(LEADERSHIP_ATTRIBUTE, leadership, RequestAttributes.SCOPE_REQUEST);
        return leadership;
    }

    private Leadership readLeadership() {
        return Leadership.read(departmentRepository.findAll(), teamRepository.findAll(), employees);
    }
}
