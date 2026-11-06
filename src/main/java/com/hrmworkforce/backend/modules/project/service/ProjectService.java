package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.response.PageResponse;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.organization.service.OrgQueryService;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.ProjectCreateRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.ProjectListItem;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.ProjectResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.ProjectUpdateRequest;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.enums.ProjectStatus;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.ProjectRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository.ProjectTaskCount;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectService {

    // UUID không trùng ai: người chưa có hồ sơ chỉ thấy dự án nếu có quyền xem hết.
    private static final UUID NOBODY = new UUID(0, 0);

    private final ProjectRepository projectRepository;
    private final ProjectMemberRepository memberRepository;
    private final TaskRepository taskRepository;
    private final ProjectMemberService memberService;
    private final ProjectAccessService access;
    private final OrgQueryService orgQueryService;
    private final ProjectPeople people;
    private final CurrentUserProvider currentUser;

    public PageResponse<ProjectListItem> list(String q, ProjectStatus status, boolean mine, Pageable pageable) {
        UUID me = currentUser.employeeId().orElse(NOBODY);
        String pattern = q == null || q.isBlank() ? "%" : "%" + q.trim().toLowerCase() + "%";
        boolean all = access.seesAllProjects() && !mine;
        Page<Project> page = projectRepository.search(all, me, status == null, status == null ? ProjectStatus.ACTIVE : status,
                pattern, pageable);
        List<UUID> ids = page.getContent().stream().map(Project::getId).toList();
        Map<UUID, Person> pms = people.of(page.getContent().stream().map(Project::getPmEmployeeId).toList());
        Map<UUID, Long> memberCounts = ids.isEmpty() ? Map.of() : memberRepository.findByProjectIdInAndLeftOnIsNull(ids)
                .stream().collect(Collectors.groupingBy(ProjectMember::getProjectId, Collectors.counting()));
        Map<UUID, Integer> taskCounts = ids.isEmpty() ? Map.of() : taskRepository.countByProject(ids).stream()
                .collect(Collectors.toMap(ProjectTaskCount::getProjectId, c -> (int) c.getCount()));
        Map<UUID, ProjectRole> roles = ids.isEmpty() ? Map.of()
                : memberRepository.findByProjectIdInAndEmployeeIdAndLeftOnIsNull(ids, me).stream()
                .collect(Collectors.toMap(ProjectMember::getProjectId, ProjectMember::getRole));
        return PageResponse.from(page, p -> new ProjectListItem(p.getId(), p.getCode(), p.getName(), p.getType(),
                p.getStatus(), p.isSprintEnabled(), pms.get(p.getPmEmployeeId()), p.getStartDate(), p.getEndDate(),
                memberCounts.getOrDefault(p.getId(), 0L).intValue(), taskCounts.getOrDefault(p.getId(), 0),
                roles.get(p.getId())));
    }

    public ProjectResponse getByCode(String code) {
        Project project = projectRepository.findByCode(code.toUpperCase())
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_NOT_FOUND));
        access.require(project, ProjectAction.VIEW_PROJECT);
        return response(project);
    }

    @Transactional
    public ProjectResponse create(ProjectCreateRequest request) {
        if (projectRepository.existsByCode(request.code())) {
            throw new BusinessException(ErrorCode.PROJECT_CODE_EXISTS);
        }
        requireDates(request.startDate(), request.endDate());
        requireDepartment(request.ownerDepartmentId());
        people.requireWorking(request.pmEmployeeId());
        Project project = new Project();
        project.setCode(request.code());
        project.setOwnerEmployeeId(currentUser.employeeId().orElse(null));
        project.setName(request.name().trim());
        project.setDescription(request.description());
        project.setType(request.type());
        project.setBillable(Boolean.TRUE.equals(request.billable()));
        project.setPmEmployeeId(request.pmEmployeeId());
        project.setOwnerDepartmentId(request.ownerDepartmentId());
        project.setSprintEnabled(Boolean.TRUE.equals(request.sprintEnabled()));
        project.setStartDate(request.startDate());
        project.setEndDate(request.endDate());
        projectRepository.saveAndFlush(project);
        memberService.appointPm(project, request.pmEmployeeId());
        return response(project);
    }

    @Transactional
    public ProjectResponse update(UUID id, ProjectUpdateRequest request) {
        Project project = access.load(id);
        access.requireWrite(project, ProjectAction.MANAGE_PROJECT);
        ProjectAccessService.requireVersion(project.getVersion(), request.version());
        requireDates(request.startDate(), request.endDate());
        requireDepartment(request.ownerDepartmentId());
        if (!project.getPmEmployeeId().equals(request.pmEmployeeId())) {
            people.requireWorking(request.pmEmployeeId());
            project.setPmEmployeeId(request.pmEmployeeId());
            memberService.appointPm(project, request.pmEmployeeId());
        }
        project.setName(request.name().trim());
        project.setDescription(request.description());
        project.setType(request.type());
        project.setBillable(Boolean.TRUE.equals(request.billable()));
        project.setOwnerDepartmentId(request.ownerDepartmentId());
        project.setSprintEnabled(Boolean.TRUE.equals(request.sprintEnabled()));
        project.setStartDate(request.startDate());
        project.setEndDate(request.endDate());
        projectRepository.flush();
        return response(project);
    }

    @Transactional
    public ProjectResponse setStatus(UUID id, ProjectStatus status) {
        Project project = access.load(id);
        access.require(project, ProjectAction.MANAGE_PROJECT);
        project.setStatus(status);
        projectRepository.flush();
        return response(project);
    }

    private ProjectResponse response(Project p) {
        ProjectRole role = currentUser.employeeId().flatMap(me -> memberRepository
                .findByProjectIdAndEmployeeIdAndLeftOnIsNull(p.getId(), me)).map(ProjectMember::getRole).orElse(null);
        return new ProjectResponse(p.getId(), p.getCode(), p.getName(), p.getDescription(), p.getType(), p.isBillable(),
                p.getStatus(), p.isSprintEnabled(), people.of(p.getPmEmployeeId()), p.getOwnerDepartmentId(),
                p.getStartDate(), p.getEndDate(), p.getVersion(), role, access.projectCan(p));
    }

    private void requireDepartment(UUID departmentId) {
        if (departmentId != null && !orgQueryService.departmentExists(departmentId)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "Department does not exist");
        }
    }

    private static void requireDates(LocalDate start, LocalDate end) {
        if (start != null && end != null && end.isBefore(start)) {
            throw new BusinessException(ErrorCode.VALIDATION_ERROR, "End date is before start date");
        }
    }
}
