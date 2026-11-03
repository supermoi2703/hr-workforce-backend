package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgChartDepartmentResponse;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgChartMemberResponse;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgChartOfficeResponse;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgChartPersonResponse;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgChartResponse;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgChartTeamResponse;
import com.hrmworkforce.backend.modules.organization.dto.response.OrgUnitRefResponse;
import com.hrmworkforce.backend.modules.organization.entity.Department;
import com.hrmworkforce.backend.modules.organization.entity.Office;
import com.hrmworkforce.backend.modules.organization.entity.Position;
import com.hrmworkforce.backend.modules.organization.entity.Team;
import com.hrmworkforce.backend.modules.organization.repository.DepartmentRepository;
import com.hrmworkforce.backend.modules.organization.repository.OfficeRepository;
import com.hrmworkforce.backend.modules.organization.repository.PositionRepository;
import com.hrmworkforce.backend.modules.organization.repository.TeamRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Cây tổ chức cho màn hình {@code /organization} (README mục 11): phòng ban → team kèm trưởng và số người, số người
 * theo văn phòng, danh sách người của một nút trên cây.
 * <p>
 * Mọi người đã đăng nhập đều xem được (06 C1: "mọi người xem cây tổ chức"), nên <b>không lọc theo phạm vi dữ liệu</b>
 * và chỉ trả cột danh bạ (xem {@link OrgChartMemberResponse}). "Người" = nhân viên đang làm việc (trừ
 * {@code TERMINATED}), giống {@link OrgQueryService}. Trưởng đơn vị theo {@link Leadership}: trưởng không còn hợp lệ
 * thì hiển thị là chỗ trống. Đọc hết rồi tính trong bộ nhớ (~1.000 người, ~100 team), không cache.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class OrgChartService {

    /** Sắp họ tên theo bảng chữ cái tiếng Việt (Ă, Â sau A; Đ sau D), không theo mã Unicode. */
    private static final Locale NAME_LOCALE = Locale.forLanguageTag("vi");

    /** Ban Giám đốc trước, còn lại theo mã. */
    private static final Comparator<Department> DEPARTMENT_ORDER =
            Comparator.comparing(Department::isExecutive, Comparator.reverseOrder()).thenComparing(Department::getCode);

    private final OfficeRepository officeRepository;
    private final DepartmentRepository departmentRepository;
    private final TeamRepository teamRepository;
    private final PositionRepository positionRepository;
    private final WorkingEmployees employees;

    /**
     * Phòng ban đang dùng → team đang dùng, kèm trưởng còn hợp lệ và số người đang làm việc.
     *
     * @param officeId null = cả công ty. Có giá trị thì chỉ đếm người của văn phòng đó và bỏ các phòng / team không có
     *                 ai ở văn phòng đó. Trưởng đơn vị vẫn hiện dù làm ở văn phòng khác (trưởng là của cả đơn vị)
     * @throws BusinessException {@code RESOURCE_NOT_FOUND} nếu văn phòng không tồn tại
     */
    public OrgChartResponse tree(UUID officeId) {
        if (officeId != null && !officeRepository.existsById(officeId)) {
            throw new BusinessException(ErrorCode.RESOURCE_NOT_FOUND, "Office not found");
        }
        List<Department> departments = departmentRepository.findAll();
        List<Team> teams = teamRepository.findAll();
        Leadership leadership = Leadership.read(departments, teams, employees);
        Map<UUID, Set<UUID>> activeTeamIds = activeTeamIdsByDepartment(teams);
        Map<UUID, List<Team>> activeTeams = teams.stream()
                .filter(Team::isActive)
                .sorted(Comparator.comparing(Team::getCode))
                .collect(Collectors.groupingBy(team -> team.getDepartment().getId()));

        List<EmployeeSummary> people = employees.list(new EmployeeSearchCriteria(officeId, null, null, null, null));
        Map<UUID, Long> perDepartment = countBy(people.stream(), EmployeeSummary::departmentId);
        Map<UUID, Long> perTeam = countBy(people.stream(), EmployeeSummary::teamId);
        Map<UUID, Long> withoutTeamPerDepartment = countBy(
                people.stream().filter(employee -> withoutTeam(employee, activeTeamIds)), EmployeeSummary::departmentId);
        Map<UUID, Long> directStaffPerDepartment = countBy(
                people.stream()
                        .filter(employee -> withoutTeam(employee, activeTeamIds))
                        .filter(employee -> !leadership.isDepartmentHead(employee)),
                EmployeeSummary::departmentId);

        boolean byOffice = officeId != null;
        List<OrgChartDepartmentResponse> nodes = new ArrayList<>();
        for (Department department : departments.stream().filter(Department::isActive).sorted(DEPARTMENT_ORDER)
                .toList()) {
            List<OrgChartTeamResponse> teamNodes = activeTeams.getOrDefault(department.getId(), List.of()).stream()
                    .map(team -> new OrgChartTeamResponse(team.getId(), team.getCode(), team.getName(),
                            leadership.teamLead(team.getId()).map(OrgChartService::person).orElse(null),
                            perTeam.getOrDefault(team.getId(), 0L)))
                    .filter(team -> !byOffice || team.employeeCount() > 0)
                    .toList();
            long employeeCount = perDepartment.getOrDefault(department.getId(), 0L);
            if (byOffice && employeeCount == 0 && teamNodes.isEmpty()) {
                continue;
            }
            OrgChartPersonResponse head = leadership.departmentHead(department.getId())
                    .map(OrgChartService::person)
                    .orElse(null);
            nodes.add(new OrgChartDepartmentResponse(department.getId(), department.getCode(), department.getName(),
                    department.isExecutive(), head, employeeCount,
                    withoutTeamPerDepartment.getOrDefault(department.getId(), 0L),
                    directStaffPerDepartment.getOrDefault(department.getId(), 0L), teamNodes));
        }
        return new OrgChartResponse(people.size(), nodes);
    }

    /** Văn phòng đang dùng kèm số người đang làm việc, sắp theo mã. */
    public List<OrgChartOfficeResponse> offices() {
        Map<UUID, Long> perOffice = countBy(employees.list(EmployeeSearchCriteria.all()).stream(),
                EmployeeSummary::officeId);
        return officeRepository.findAllByActiveOrderByCodeAsc(true).stream()
                .map(office -> new OrgChartOfficeResponse(office.getId(), office.getCode(), office.getName(),
                        office.getCity(), perOffice.getOrDefault(office.getId(), 0L)))
                .toList();
    }

    /**
     * Người đang làm việc của một nút trên cây. Các bộ lọc kết hợp với nhau (AND); để trống thì không lọc, id không tồn
     * tại thì trang rỗng. Thứ tự cố định: trưởng phòng (kể cả giám đốc), rồi trưởng team, rồi theo họ tên; không nhận
     * sắp xếp từ client.
     *
     * @param keyword     mã nhân viên hoặc một phần họ tên, không phân biệt hoa thường
     * @param withoutTeam true = chỉ người của {@code departmentId} không thuộc team nào đang dùng của phòng (nút "chưa
     *                    thuộc team"); phải có {@code departmentId} và không đi cùng {@code teamId}
     * @throws BusinessException {@code VALIDATION_ERROR} nếu {@code withoutTeam} thiếu {@code departmentId} hoặc đi
     *                           cùng {@code teamId}
     */
    public PageResponse<OrgChartMemberResponse> members(UUID officeId, UUID departmentId, UUID teamId,
                                                        boolean withoutTeam, String keyword, Pageable pageable) {
        if (withoutTeam && (departmentId == null || teamId != null)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR,
                    "withoutTeam=true needs departmentId and cannot be combined with teamId");
        }
        List<Department> departments = departmentRepository.findAll();
        List<Team> teams = teamRepository.findAll();
        Leadership leadership = Leadership.read(departments, teams, employees);
        Map<UUID, Set<UUID>> activeTeamIds = activeTeamIdsByDepartment(teams);

        Collator byName = Collator.getInstance(NAME_LOCALE);
        List<EmployeeSummary> matching = employees
                .list(new EmployeeSearchCriteria(officeId, departmentId, teamId, null, keyword)).stream()
                .filter(employee -> !withoutTeam || withoutTeam(employee, activeTeamIds))
                .sorted(Comparator.comparingInt((EmployeeSummary employee) -> rank(employee, leadership))
                        .thenComparing(EmployeeSummary::fullName, byName)
                        .thenComparing(EmployeeSummary::employeeCode))
                .toList();

        int from = (int) Math.min(pageable.getOffset(), matching.size());
        int to = Math.min(from + pageable.getPageSize(), matching.size());
        List<EmployeeSummary> page = matching.subList(from, to);
        if (page.isEmpty()) {
            return PageResponse.from(new PageImpl<>(List.of(), pageable, matching.size()));
        }

        Map<UUID, OrgUnitRefResponse> officeRefs = officeRepository
                .findAllById(page.stream().map(EmployeeSummary::officeId).distinct().toList()).stream()
                .collect(Collectors.toMap(Office::getId,
                        office -> new OrgUnitRefResponse(office.getId(), office.getCode(), office.getName())));
        Map<UUID, OrgUnitRefResponse> positionRefs = positionRepository
                .findAllById(page.stream().map(EmployeeSummary::positionId).distinct().toList()).stream()
                .collect(Collectors.toMap(Position::getId,
                        position -> new OrgUnitRefResponse(position.getId(), position.getCode(), position.getName())));
        Map<UUID, OrgUnitRefResponse> departmentRefs = departments.stream()
                .collect(Collectors.toMap(Department::getId,
                        department -> new OrgUnitRefResponse(department.getId(), department.getCode(),
                                department.getName())));
        Map<UUID, OrgUnitRefResponse> teamRefs = teams.stream()
                .collect(Collectors.toMap(Team::getId,
                        team -> new OrgUnitRefResponse(team.getId(), team.getCode(), team.getName())));

        List<OrgChartMemberResponse> content = page.stream()
                .map(employee -> new OrgChartMemberResponse(employee.id(), employee.employeeCode(),
                        employee.fullName(), employee.workEmail(), positionRefs.get(employee.positionId()),
                        officeRefs.get(employee.officeId()), departmentRefs.get(employee.departmentId()),
                        employee.teamId() == null ? null : teamRefs.get(employee.teamId()),
                        leadership.isDepartmentHead(employee), leadership.isTeamLead(employee)))
                .toList();
        return PageResponse.from(new PageImpl<>(content, pageable, matching.size()));
    }

    /** Trưởng phòng (kể cả giám đốc) trước, rồi trưởng team, rồi những người còn lại. */
    private static int rank(EmployeeSummary employee, Leadership leadership) {
        if (leadership.isDepartmentHead(employee)) {
            return 0;
        }
        return leadership.isTeamLead(employee) ? 1 : 2;
    }

    /**
     * Không thuộc team nào đang dùng của phòng mình: không có team, team đã ngừng dùng, hoặc team của phòng khác (dữ
     * liệu lệch). Nhờ vậy ai thuộc một phòng đang dùng cũng hiện ở đâu đó dưới phòng đó.
     */
    private static boolean withoutTeam(EmployeeSummary employee, Map<UUID, Set<UUID>> activeTeamIds) {
        return employee.teamId() == null
                || !activeTeamIds.getOrDefault(employee.departmentId(), Set.of()).contains(employee.teamId());
    }

    /** departments.id → id các team đang dùng của phòng. */
    private static Map<UUID, Set<UUID>> activeTeamIdsByDepartment(List<Team> teams) {
        return teams.stream()
                .filter(Team::isActive)
                .collect(Collectors.groupingBy(team -> team.getDepartment().getId(),
                        Collectors.mapping(Team::getId, Collectors.toSet())));
    }

    /** Đếm theo khóa; người có khóa null (vd không thuộc team) không được đếm. */
    private static Map<UUID, Long> countBy(Stream<EmployeeSummary> people, Function<EmployeeSummary, UUID> key) {
        return people.filter(employee -> key.apply(employee) != null)
                .collect(Collectors.groupingBy(key, Collectors.counting()));
    }

    private static OrgChartPersonResponse person(EmployeeSummary employee) {
        return new OrgChartPersonResponse(employee.id(), employee.employeeCode(), employee.fullName());
    }
}
