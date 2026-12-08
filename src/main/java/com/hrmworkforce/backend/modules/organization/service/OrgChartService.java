package com.hrmworkforce.backend.modules.organization.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.datascope.service.DataScopeService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSearchCriteria;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.service.EmployeeAvatarService;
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
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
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
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Cây tổ chức cho màn hình {@code /organization} (README mục 11): phòng ban → team kèm trưởng và số người, số người
 * theo văn phòng, danh sách người của một nút trên cây.
 * <p>
 * Mọi người đã đăng nhập đều xem được <b>khung</b> (phòng ban, team, trưởng phòng); <b>người</b> thì lọc theo
 * {@link OrgChartViewer}: phạm vi {@code employee:read} + phòng ban của mình + trưởng các phòng. Đơn vị mà người xem không
 * thấy hết người thì bị đánh dấu {@code restricted}: không có số người; trưởng team chỉ hiện nếu người xem thấy được. Chỉ trả cột danh bạ
 * (xem {@link OrgChartMemberResponse}). "Người" = nhân viên đang làm việc (trừ {@code TERMINATED}), giống
 * {@link OrgQueryService}. Trưởng đơn vị theo {@link Leadership}: trưởng không còn hợp lệ thì hiển thị là chỗ trống. Đọc
 * hết rồi tính trong bộ nhớ (~1.000 người, ~100 team), không cache.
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
    private final DataScopeService dataScopeService;
    private final CurrentUserProvider currentUserProvider;
    private final EmployeeAvatarService avatars;

    /**
     * Phòng ban đang dùng → team đang dùng, kèm trưởng còn hợp lệ và số người đang làm việc. Đơn vị người xem không thấy
     * hết người: {@code restricted = true}, các số người là null. Trưởng team chỉ hiện nếu người xem thấy được (null thì
     * với team restricted có thể là bị ẩn, không chắc là chỗ trống).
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
        OrgChartViewer viewer = viewer(leadership);
        Map<UUID, Set<UUID>> activeTeamIds = activeTeamIdsByDepartment(teams);
        Map<UUID, List<Team>> activeTeams = teams.stream()
                .filter(Team::isActive)
                .sorted(Comparator.comparing(Team::getCode))
                .collect(Collectors.groupingBy(team -> team.getDepartment().getId()));

        List<EmployeeSummary> people = employees.list(new EmployeeSearchCriteria(officeId, null, null, null, null));
        Map<UUID, List<EmployeeSummary>> perDepartment = groupBy(people, EmployeeSummary::departmentId);
        Map<UUID, List<EmployeeSummary>> perTeam = groupBy(people, EmployeeSummary::teamId);

        Map<UUID, String> avatarUrls = avatars.urlsOf(visibleLeaders(departments, activeTeams, leadership, viewer));

        boolean byOffice = officeId != null;
        List<OrgChartDepartmentResponse> nodes = new ArrayList<>();
        for (Department department : departments.stream().filter(Department::isActive).sorted(DEPARTMENT_ORDER)
                .toList()) {
            List<OrgChartTeamResponse> teamNodes = new ArrayList<>();
            for (Team team : activeTeams.getOrDefault(department.getId(), List.of())) {
                List<EmployeeSummary> members = perTeam.getOrDefault(team.getId(), List.of());
                if (byOffice && members.isEmpty()) {
                    continue;
                }
                boolean restricted = !viewer.canSeeAll(members, leadership);
                OrgChartPersonResponse lead = leadership.teamLead(team.getId())
                        .filter(person -> viewer.canSee(person, leadership))
                        .map(person -> person(person, avatarUrls))
                        .orElse(null);
                teamNodes.add(new OrgChartTeamResponse(team.getId(), team.getCode(), team.getName(), lead,
                        restricted ? null : (long) members.size(), restricted));
            }
            List<EmployeeSummary> members = perDepartment.getOrDefault(department.getId(), List.of());
            if (byOffice && members.isEmpty() && teamNodes.isEmpty()) {
                continue;
            }
            boolean restricted = !viewer.canSeeAll(members, leadership);
            List<EmployeeSummary> withoutTeam = members.stream()
                    .filter(employee -> withoutTeam(employee, activeTeamIds))
                    .toList();
            long directStaff = withoutTeam.stream().filter(employee -> !leadership.isDepartmentHead(employee)).count();
            OrgChartPersonResponse head = leadership.departmentHead(department.getId())
                    .map(person -> person(person, avatarUrls))
                    .orElse(null);
            nodes.add(new OrgChartDepartmentResponse(department.getId(), department.getCode(), department.getName(),
                    department.isExecutive(), head,
                    restricted ? null : (long) members.size(),
                    restricted ? null : (long) withoutTeam.size(),
                    restricted ? null : directStaff,
                    restricted, teamNodes));
        }
        Long total = viewer.canSeeAll(people, leadership) ? (long) people.size() : null;
        return new OrgChartResponse(total, nodes);
    }

    /** Văn phòng đang dùng kèm số người đang làm việc (null nếu người xem không thấy hết người ở đó), sắp theo mã. */
    public List<OrgChartOfficeResponse> offices() {
        Leadership leadership = Leadership.read(departmentRepository.findAll(), teamRepository.findAll(), employees);
        OrgChartViewer viewer = viewer(leadership);
        Map<UUID, List<EmployeeSummary>> perOffice = groupBy(employees.list(EmployeeSearchCriteria.all()),
                EmployeeSummary::officeId);
        return officeRepository.findAllByActiveOrderByCodeAsc(true).stream()
                .map(office -> {
                    List<EmployeeSummary> people = perOffice.getOrDefault(office.getId(), List.of());
                    Long count = viewer.canSeeAll(people, leadership) ? (long) people.size() : null;
                    return new OrgChartOfficeResponse(office.getId(), office.getCode(), office.getName(),
                            office.getCity(), count);
                })
                .toList();
    }

    /**
     * Người đang làm việc của một nút trên cây, trong phạm vi người xem ({@link OrgChartViewer}): nút ngoài phạm vi chỉ
     * còn trưởng phòng. Các bộ lọc kết hợp với nhau (AND); để trống thì không lọc, id không tồn tại thì trang rỗng. Thứ
     * tự cố định: trưởng phòng (kể cả giám đốc), rồi trưởng team, rồi theo họ tên; không nhận sắp xếp từ client.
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
        return search(new EmployeeSearchCriteria(officeId, departmentId, teamId, null, keyword), withoutTeam,
                true, pageable);
    }

    /**
     * Tìm người đang làm việc theo mã hoặc họ tên trong <b>cả công ty, không lọc phạm vi</b>. Chỉ dành cho module khác
     * đã tự kiểm tra người gọi được chọn người ngoài phòng mình (vd ô chọn người của dự án); không mở ra controller.
     */
    public List<OrgChartMemberResponse> searchDirectory(String keyword, int limit) {
        return search(new EmployeeSearchCriteria(null, null, null, null, keyword), false, false,
                Pageable.ofSize(limit)).content();
    }

    /** @param scoped true = lọc theo phạm vi người đang đăng nhập; false = cả công ty */
    private PageResponse<OrgChartMemberResponse> search(EmployeeSearchCriteria criteria, boolean withoutTeam,
                                                        boolean scoped, Pageable pageable) {
        List<Department> departments = departmentRepository.findAll();
        List<Team> teams = teamRepository.findAll();
        Leadership leadership = Leadership.read(departments, teams, employees);
        OrgChartViewer viewer = scoped ? viewer(leadership) : OrgChartViewer.EVERYONE;
        Map<UUID, Set<UUID>> activeTeamIds = activeTeamIdsByDepartment(teams);

        Collator byName = Collator.getInstance(NAME_LOCALE);
        List<EmployeeSummary> matching = employees.list(criteria).stream()
                .filter(employee -> viewer.canSee(employee, leadership))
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

        // Một lần ký link cho cả trang, chỉ những người đã qua lọc phạm vi ở trên
        Map<UUID, String> avatarUrls = avatars.urlsOf(page.stream().map(EmployeeSummary::id).toList());
        List<OrgChartMemberResponse> content = page.stream()
                .map(employee -> new OrgChartMemberResponse(employee.id(), employee.employeeCode(),
                        employee.fullName(), employee.workEmail(), positionRefs.get(employee.positionId()),
                        officeRefs.get(employee.officeId()), departmentRefs.get(employee.departmentId()),
                        employee.teamId() == null ? null : teamRefs.get(employee.teamId()),
                        leadership.isDepartmentHead(employee), leadership.isTeamLead(employee),
                        avatarUrls.get(employee.id())))
                .toList();
        return PageResponse.from(new PageImpl<>(content, pageable, matching.size()));
    }

    /**
     * Phạm vi của người đang đăng nhập: phạm vi ALL của {@code employee:read} thì thấy hết; còn lại là tập người trong
     * phạm vi (rỗng nếu không có quyền) cộng phòng ban của mình, cộng trưởng team của các team có người mình thấy.
     */
    private OrgChartViewer viewer(Leadership leadership) {
        Optional<Set<UUID>> scope = dataScopeService.visibleEmployeeIds(PermissionCodes.EMPLOYEE_READ);
        if (scope.isEmpty()) {
            return OrgChartViewer.EVERYONE;
        }
        UUID ownDepartmentId = currentUserProvider.employeeId()
                .flatMap(employees::find)
                .filter(WorkingEmployees::isWorking)
                .map(EmployeeSummary::departmentId)
                .orElse(null);
        return new OrgChartViewer(false, scope.get(), ownDepartmentId, Set.of())
                .withLeadsOf(employees.list(EmployeeSearchCriteria.all()), leadership);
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

    /** Gom theo khóa; người có khóa null (vd không thuộc team) bị bỏ qua. */
    private static Map<UUID, List<EmployeeSummary>> groupBy(List<EmployeeSummary> people,
                                                             Function<EmployeeSummary, UUID> key) {
        return people.stream()
                .filter(employee -> key.apply(employee) != null)
                .collect(Collectors.groupingBy(key));
    }

    private static OrgChartPersonResponse person(EmployeeSummary employee, Map<UUID, String> avatarUrls) {
        return new OrgChartPersonResponse(employee.id(), employee.employeeCode(), employee.fullName(),
                avatarUrls.get(employee.id()));
    }

    /**
     * Trưởng phòng (luôn hiện) và trưởng team người xem thấy được của các đơn vị đang dùng: để xin link ảnh một lần cho
     * cả cây. Có thể dư vài người của đơn vị bị bỏ khi lọc theo văn phòng; không sao vì đều là người được thấy.
     */
    private static List<UUID> visibleLeaders(List<Department> departments, Map<UUID, List<Team>> activeTeams,
                                             Leadership leadership, OrgChartViewer viewer) {
        List<UUID> ids = new ArrayList<>();
        departments.stream().filter(Department::isActive).forEach(department -> leadership
                .departmentHead(department.getId()).ifPresent(head -> ids.add(head.id())));
        activeTeams.values().stream().flatMap(List::stream).forEach(team -> leadership.teamLead(team.getId())
                .filter(lead -> viewer.canSee(lead, leadership))
                .ifPresent(lead -> ids.add(lead.id())));
        return ids;
    }
}
