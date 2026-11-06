package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.AttachedTeam;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.MemberRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.MemberResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.MemberUpdateRequest;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.MembersResponse;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.entity.ProjectTeam;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.entity.WorkTeam;
import com.hrmworkforce.backend.modules.project.enums.MemberSource;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.enums.TaskEventKind;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository.AllocationTotal;
import com.hrmworkforce.backend.modules.project.repository.ProjectTeamRepository;
import com.hrmworkforce.backend.modules.project.repository.TaskRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/*
 Thành viên dự án. project_members là nguồn chính cho quyền và % thời gian; gắn đội chỉ là cách thêm nhiều người cùng lúc.
 Danh sách được chụp lúc gắn: đội đổi người thì bấm đồng bộ.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectMemberService {

    private final ProjectAccessService access;
    private final ProjectMemberRepository memberRepository;
    private final ProjectTeamRepository projectTeamRepository;
    private final TaskRepository taskRepository;
    private final WorkTeamService workTeamService;
    private final TaskEventRecorder events;
    private final ProjectPeople people;
    private final Clock clock;

    public MembersResponse list(UUID projectId) {
        Project project = access.load(projectId);
        access.require(project, ProjectAction.VIEW_PROJECT);
        return members(projectId);
    }

    @Transactional
    public MembersResponse add(UUID projectId, MemberRequest request) {
        Project project = managed(projectId);
        if (request.role() == ProjectRole.PM) {
            throw new BusinessException(ErrorCode.PROJECT_MEMBER_INVALID, "Change the project manager on the project");
        }
        people.requireWorking(request.employeeId());
        int percent = request.allocationPercent() == null ? 100 : request.allocationPercent();
        memberRepository.findByProjectIdAndEmployeeIdAndLeftOnIsNull(projectId, request.employeeId()).ifPresentOrElse(m -> {
            if (m.getRole() == ProjectRole.PM) {
                throw new BusinessException(ErrorCode.PROJECT_MEMBER_INVALID);
            }
            m.setRole(request.role());
            m.setAllocationPercent(percent);
            m.setSource(MemberSource.DIRECT);
            m.setSourceTeamId(null);
        }, () -> join(project.getId(), request.employeeId(), request.role(), MemberSource.DIRECT, null, percent));
        return members(projectId);
    }

    @Transactional
    public MembersResponse update(UUID projectId, UUID employeeId, MemberUpdateRequest request) {
        managed(projectId);
        ProjectMember member = requireMember(projectId, employeeId);
        if ((member.getRole() == ProjectRole.PM) != (request.role() == ProjectRole.PM)) {
            throw new BusinessException(ErrorCode.PROJECT_MEMBER_INVALID, "Change the project manager on the project");
        }
        member.setRole(request.role());
        member.setAllocationPercent(request.allocationPercent());
        return members(projectId);
    }

    @Transactional
    public MembersResponse remove(UUID projectId, UUID employeeId) {
        Project project = managed(projectId);
        ProjectMember member = requireMember(projectId, employeeId);
        if (member.getRole() == ProjectRole.PM) {
            throw new BusinessException(ErrorCode.PROJECT_PM_REMOVAL);
        }
        leave(project, member);
        return members(projectId);
    }

    @Transactional
    public MembersResponse attachTeam(UUID projectId, UUID workTeamId) {
        Project project = managed(projectId);
        WorkTeam team = workTeamService.load(workTeamId);
        if (projectTeamRepository.findByProjectIdAndWorkTeamId(projectId, workTeamId).isEmpty()) {
            ProjectTeam link = new ProjectTeam();
            link.setProjectId(projectId);
            link.setWorkTeamId(team.getId());
            projectTeamRepository.saveAndFlush(link);
        }
        addMissing(project, workTeamId);
        return members(projectId);
    }

    // Thêm người mới của đội, bỏ người đã rời đội. Người được thêm trực tiếp không bị đụng tới.
    @Transactional
    public MembersResponse syncTeam(UUID projectId, UUID workTeamId) {
        Project project = managed(projectId);
        requireAttached(projectId, workTeamId);
        addMissing(project, workTeamId);
        Set<UUID> inTeam = Set.copyOf(workTeamService.memberIds(workTeamId));
        memberRepository.findByProjectIdAndLeftOnIsNull(projectId).stream()
                .filter(m -> m.getSource() == MemberSource.TEAM && workTeamId.equals(m.getSourceTeamId()))
                .filter(m -> !inTeam.contains(m.getEmployeeId()))
                .forEach(m -> detachFromTeam(project, m, workTeamId));
        return members(projectId);
    }

    @Transactional
    public MembersResponse detachTeam(UUID projectId, UUID workTeamId) {
        Project project = managed(projectId);
        ProjectTeam link = requireAttached(projectId, workTeamId);
        projectTeamRepository.delete(link);
        projectTeamRepository.flush();
        memberRepository.findByProjectIdAndLeftOnIsNull(projectId).stream()
                .filter(m -> m.getSource() == MemberSource.TEAM && workTeamId.equals(m.getSourceTeamId()))
                .forEach(m -> detachFromTeam(project, m, workTeamId));
        return members(projectId);
    }

    // PM mới phải là thành viên vai trò PM; PM cũ thành thành viên thường.
    @Transactional
    public void appointPm(Project project, UUID newPm) {
        memberRepository.findByProjectIdAndLeftOnIsNull(project.getId()).stream()
                .filter(m -> m.getRole() == ProjectRole.PM && !m.getEmployeeId().equals(newPm))
                .forEach(m -> m.setRole(ProjectRole.MEMBER));
        memberRepository.findByProjectIdAndEmployeeIdAndLeftOnIsNull(project.getId(), newPm).ifPresentOrElse(
                m -> m.setRole(ProjectRole.PM),
                () -> join(project.getId(), newPm, ProjectRole.PM, MemberSource.DIRECT, null, 100));
        memberRepository.flush();
    }

    private void addMissing(Project project, UUID workTeamId) {
        for (UUID employeeId : workTeamService.memberIds(workTeamId)) {
            boolean exists = memberRepository
                    .findByProjectIdAndEmployeeIdAndLeftOnIsNull(project.getId(), employeeId).isPresent();
            if (!exists) {
                join(project.getId(), employeeId, ProjectRole.MEMBER, MemberSource.TEAM, workTeamId, 100);
            }
        }
    }

    // Người còn thuộc một đội khác đang gắn với dự án thì ở lại, chuyển nguồn sang đội đó.
    private void detachFromTeam(Project project, ProjectMember member, UUID workTeamId) {
        for (ProjectTeam other : projectTeamRepository.findByProjectId(project.getId())) {
            if (!other.getWorkTeamId().equals(workTeamId)
                    && workTeamService.memberIds(other.getWorkTeamId()).contains(member.getEmployeeId())) {
                member.setSourceTeamId(other.getWorkTeamId());
                return;
            }
        }
        if (member.getRole() != ProjectRole.PM) {
            leave(project, member);
        }
    }

    // Rời dự án: việc đang mở của người đó về "chưa giao" để PM thấy ở thẻ Chưa giao.
    private void leave(Project project, ProjectMember member) {
        member.setLeftOn(LocalDate.now(clock));
        memberRepository.flush();
        for (Task task : taskRepository.findByProjectIdAndAssigneeEmployeeId(project.getId(), member.getEmployeeId())) {
            if (task.getStatus().isOpen()) {
                task.setAssigneeEmployeeId(null);
                events.record(task, TaskEventKind.ASSIGNEE_CHANGED, member.getEmployeeId().toString(), null);
            }
        }
    }

    private void join(UUID projectId, UUID employeeId, ProjectRole role, MemberSource source, UUID teamId, int percent) {
        ProjectMember member = new ProjectMember();
        member.setProjectId(projectId);
        member.setEmployeeId(employeeId);
        member.setRole(role);
        member.setSource(source);
        member.setSourceTeamId(teamId);
        member.setAllocationPercent(percent);
        member.setJoinedOn(LocalDate.now(clock));
        memberRepository.saveAndFlush(member);
    }

    private Project managed(UUID projectId) {
        Project project = access.load(projectId);
        access.requireWrite(project, ProjectAction.MANAGE_MEMBERS);
        return project;
    }

    private ProjectMember requireMember(UUID projectId, UUID employeeId) {
        return memberRepository.findByProjectIdAndEmployeeIdAndLeftOnIsNull(projectId, employeeId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_MEMBER_INVALID));
    }

    private ProjectTeam requireAttached(UUID projectId, UUID workTeamId) {
        return projectTeamRepository.findByProjectIdAndWorkTeamId(projectId, workTeamId)
                .orElseThrow(() -> new BusinessException(ErrorCode.WORK_TEAM_NOT_FOUND));
    }

    private MembersResponse members(UUID projectId) {
        List<ProjectMember> rows = memberRepository.findByProjectIdAndLeftOnIsNull(projectId);
        List<UUID> ids = rows.stream().map(ProjectMember::getEmployeeId).toList();
        Map<UUID, Person> persons = people.of(ids);
        Map<UUID, Integer> totals = ids.isEmpty() ? Map.of() : memberRepository.allocationTotals(ids).stream()
                .collect(Collectors.toMap(AllocationTotal::getEmployeeId, t -> t.getTotal().intValue()));
        Map<UUID, Long> open = taskRepository.findByProjectId(projectId).stream()
                .filter(t -> t.getStatus().isOpen() && t.getAssigneeEmployeeId() != null)
                .collect(Collectors.groupingBy(Task::getAssigneeEmployeeId, Collectors.counting()));
        Map<UUID, String> teamNames = new HashMap<>();
        List<AttachedTeam> teams = projectTeamRepository.findByProjectId(projectId).stream().map(link -> {
            WorkTeam team = workTeamService.load(link.getWorkTeamId());
            teamNames.put(team.getId(), team.getName());
            return new AttachedTeam(team.getId(), team.getCode(), team.getName(),
                    workTeamService.memberIds(team.getId()).size());
        }).toList();
        List<MemberResponse> members = rows.stream()
                .sorted(Comparator.comparing((ProjectMember m) -> m.getRole().ordinal())
                        .thenComparing(m -> persons.containsKey(m.getEmployeeId())
                                ? persons.get(m.getEmployeeId()).fullName() : ""))
                .map(m -> new MemberResponse(persons.get(m.getEmployeeId()), m.getRole(), m.getSource(),
                        teamNames.get(m.getSourceTeamId()), m.getAllocationPercent(),
                        totals.getOrDefault(m.getEmployeeId(), m.getAllocationPercent()), m.getJoinedOn(),
                        open.getOrDefault(m.getEmployeeId(), 0L).intValue()))
                .toList();
        return new MembersResponse(teams, members);
    }
}
