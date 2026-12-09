package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.audit.enums.AuditAction;
import com.hrmworkforce.backend.modules.audit.service.AuditService;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.employee.enums.EmployeeStatus;
import com.hrmworkforce.backend.modules.employee.service.EmployeeAvatarService;
import com.hrmworkforce.backend.modules.employee.service.EmployeeQueryService;
import com.hrmworkforce.backend.modules.organization.constant.OrgConstants;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.project.dto.response.MemberSkillResponse;
import com.hrmworkforce.backend.modules.project.dto.response.ProjectMemberResponse;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.ProjectRepository;
import com.hrmworkforce.backend.modules.project.service.WorkloadService.PersonWorkload;
import com.hrmworkforce.backend.modules.skill.dto.EmployeeSkillView;
import com.hrmworkforce.backend.modules.skill.service.SkillQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Người tham gia dự án: xem danh sách, thêm bớt người quan sát. Thành viên có phân bổ sinh ra từ đề xuất đã duyệt (3.4).
 */
@Service
@RequiredArgsConstructor
public class ProjectMemberService {

    private final ProjectRepository projectRepository;
    private final ProjectMemberRepository memberRepository;
    private final ProjectAccessService accessService;
    private final EmployeeQueryService employeeQueryService;
    private final EmployeeAvatarService avatars;
    private final OrgQueryService orgQueryService;
    private final CurrentUserProvider currentUserProvider;
    private final AllocationViewerScope viewerScope;
    private final AuditService auditService;
    private final WorkloadService workloadService;
    private final SkillQueryService skillQueryService;
    private final Clock clock;

    /** Tải của thành viên tính trên 4 tuần tới. */
    private static final int LOAD_WEEKS = 4;

    /**
     * Mọi nhân viên xem được tên và vai trò. % phân bổ chỉ hiện cho người có {@code VIEW_ALLOCATION}, chính người đó,
     * trưởng phòng của người đó (người duyệt phân bổ) và người xem được lịch phân bổ của người đó
     * ({@link AllocationViewerScope}: cấp trên, HR văn phòng với người văn phòng mình).
     *
     * @param date null = người chưa rời dự án; có ngày = người có hiệu lực đúng ngày đó
     */
    @Transactional(readOnly = true)
    public List<ProjectMemberResponse> list(UUID projectId, LocalDate date) {
        if (!projectRepository.existsById(projectId)) {
            throw new BusinessException(ErrorCode.PROJECT_NOT_FOUND);
        }
        LocalDate today = today();
        Predicate<ProjectMember> shown = date == null ? row -> row.isCurrentOn(today) : row -> row.isEffectiveOn(date);
        List<ProjectMember> rows = memberRepository.findAllByProjectId(projectId).stream().filter(shown).toList();
        Map<UUID, EmployeeSummary> people = employeeQueryService
                .findByIds(rows.stream().map(ProjectMember::getEmployeeId).distinct().toList()).stream()
                .collect(Collectors.toMap(EmployeeSummary::id, Function.identity()));

        boolean seesAll = accessService.can(projectId, ProjectAction.VIEW_ALLOCATION);
        Optional<UUID> me = currentUserProvider.employeeId();
        Set<UUID> headed = me.map(orgQueryService::departmentsHeadedBy).orElse(Set.of());
        Optional<Set<UUID>> viewable = seesAll ? Optional.empty() : viewerScope.viewableEmployees();
        Predicate<ProjectMember> seesLoad = row -> row.getRole() != ProjectRole.OBSERVER
                && (seesAll || me.filter(row.getEmployeeId()::equals).isPresent()
                || headed.contains(people.get(row.getEmployeeId()).departmentId())
                || viewable.map(ids -> ids.contains(row.getEmployeeId())).orElse(true));
        // Tải 4 tuần tới tính từ task (README mục 7.2), chỉ cho người được xem; đọc một lần cho cả danh sách.
        LocalDate loadEnd = today.plusDays(LOAD_WEEKS * 7L - 1);
        Map<UUID, PersonWorkload> loads = workloadService.workload(rows.stream().filter(seesLoad)
                .map(row -> people.get(row.getEmployeeId())).distinct().toList(), today, loadEnd);
        Map<UUID, String> avatarUrls = avatars.urlsOf(people.keySet());
        // Kỹ năng cho người điều phối (PM, trưởng phòng chủ quản, giám đốc, Admin) để giao việc mà không phải sang trang
        // Kỹ năng (PM role Employee không có skill:read). Chỉ người được giao việc (PM, thành viên): người quan sát không
        // nhận việc nên không lộ kỹ năng của họ. Đọc một lần cho cả danh sách.
        Map<UUID, List<MemberSkillResponse>> skills = accessService.can(projectId, ProjectAction.EDIT_ANY_TASK)
                ? memberSkills(rows.stream().filter(row -> row.getRole() != ProjectRole.OBSERVER)
                        .map(ProjectMember::getEmployeeId).collect(Collectors.toSet()))
                : null;
        return rows.stream()
                .sorted(Comparator.comparing(ProjectMember::getRole)
                        .thenComparing(row -> people.get(row.getEmployeeId()).fullName()))
                .map(row -> {
                    EmployeeSummary person = people.get(row.getEmployeeId());
                    PersonWorkload load = seesLoad.test(row) ? loads.get(row.getEmployeeId()) : null;
                    return new ProjectMemberResponse(ProjectResponses.person(person, avatarUrls.get(person.id())), row.getRole(),
                            load == null ? null
                                    : Math.round(load.projectMinutes(projectId, today, loadEnd) / (float) LOAD_WEEKS),
                            load == null ? null : load.assessment().zone(), row.getFromDate(), row.getToDate(),
                            skills == null || row.getRole() == ProjectRole.OBSERVER ? null
                                    : skills.getOrDefault(person.id(), List.of()));
                })
                .toList();
    }

    /** Kỹ năng đang dùng của từng người, mức cao trước rồi theo tên. */
    private Map<UUID, List<MemberSkillResponse>> memberSkills(Set<UUID> employeeIds) {
        return skillQueryService.skillsOf(employeeIds).entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().stream()
                        .filter(EmployeeSkillView::skillActive)
                        .sorted(Comparator.comparingInt(EmployeeSkillView::level).reversed()
                                .thenComparing(EmployeeSkillView::skillName, String.CASE_INSENSITIVE_ORDER))
                        .map(view -> new MemberSkillResponse(view.skillId(), view.skillName(), view.level(),
                                view.confirmed()))
                        .toList()));
    }

    /** Thêm người quan sát: không có %, không qua duyệt. */
    @Transactional
    public List<ProjectMemberResponse> addObserver(UUID projectId, UUID employeeId) {
        accessService.require(projectId, ProjectAction.MANAGE_OBSERVERS);
        Project project = loadOpenForUpdate(projectId);
        EmployeeSummary employee = employeeQueryService.findById(employeeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_EMPLOYEE_INVALID));
        if (employee.status() == EmployeeStatus.TERMINATED) {
            throw new BusinessException(ErrorCode.PROJECT_EMPLOYEE_NOT_ACTIVE,
                    "Employee " + employee.employeeCode() + " has left the company");
        }
        if (memberRepository.findByProjectIdAndEmployeeIdAndToDateIsNull(projectId, employeeId).isPresent()) {
            throw new BusinessException(ErrorCode.PROJECT_EMPLOYEE_ALREADY_IN_PROJECT);
        }
        ProjectMember row = new ProjectMember();
        row.setProjectId(projectId);
        row.setEmployeeId(employeeId);
        row.setRole(ProjectRole.OBSERVER);
        row.setFromDate(today());
        memberRepository.saveAndFlush(row);
        auditService.record(ProjectService.event(AuditAction.PROJECT_OBSERVER_ADDED, project)
                .meta("employeeId", employeeId.toString()));
        return list(projectId, null);
    }

    /** Bỏ người quan sát: giữ tới hôm qua; thêm nhầm trong hôm nay thì xóa dòng. */
    @Transactional
    public void removeObserver(UUID projectId, UUID employeeId) {
        accessService.require(projectId, ProjectAction.MANAGE_OBSERVERS);
        Project project = loadOpenForUpdate(projectId);
        ProjectMember row = memberRepository.findByProjectIdAndEmployeeIdAndToDateIsNull(projectId, employeeId)
                .filter(member -> member.getRole() == ProjectRole.OBSERVER)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_OBSERVER_NOT_FOUND));
        LocalDate today = today();
        if (row.getFromDate().isBefore(today)) {
            row.setToDate(today.minusDays(1));
            memberRepository.saveAndFlush(row);
        } else {
            memberRepository.delete(row);
        }
        auditService.record(ProjectService.event(AuditAction.PROJECT_OBSERVER_REMOVED, project)
                .meta("employeeId", employeeId.toString()));
    }

    private Project loadOpenForUpdate(UUID id) {
        Project project = projectRepository.findForUpdate(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_NOT_FOUND));
        if (project.isClosed()) {
            throw new BusinessException(ErrorCode.PROJECT_CLOSED);
        }
        return project;
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(OrgConstants.BUSINESS_ZONE));
    }
}
