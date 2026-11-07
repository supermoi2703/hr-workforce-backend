package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.employee.dto.EmployeeSummary;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.TaskCan;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.enums.TaskStatus;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.ProjectRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/*
 Quyền của phần việc, sprint, năng lực. Bảng quyền vẫn ở ProjectPermissionTable; lớp này chỉ thêm luật theo từng việc
 (thành viên sửa việc mình tạo hoặc được giao) và chặn ghi khi dự án đã đóng.
 */
@Service
@RequiredArgsConstructor
public class ProjectWorkAccess {

    private final ProjectRepository projectRepository;
    private final ProjectMemberRepository memberRepository;
    private final ProjectAccessService accessService;
    private final CurrentUserProvider currentUser;
    private final ProjectPeople people;
    private final Clock clock;

    public Project load(UUID projectId) {
        return projectRepository.findById(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_NOT_FOUND));
    }

    public boolean can(Project project, ProjectAction action) {
        return accessService.can(project.getId(), action);
    }

    public void require(Project project, ProjectAction action) {
        accessService.require(project.getId(), action);
    }

    // Được một trong các quyền là đủ: tổng quan dành cho người xem việc và HR xem phân bổ.
    public void requireAny(Project project, ProjectAction... actions) {
        if (Arrays.stream(actions).noneMatch(action -> can(project, action))) {
            throw new BusinessException(ErrorCode.PROJECT_ACTION_FORBIDDEN);
        }
    }

    public void requireWrite(Project project, ProjectAction action) {
        require(project, action);
        requireOpen(project);
    }

    public void requireOpen(Project project) {
        if (project.isClosed()) {
            throw new BusinessException(ErrorCode.PROJECT_CLOSED);
        }
    }

    public boolean canEdit(Project project, Task task) {
        if (can(project, ProjectAction.EDIT_ANY_TASK)) {
            return true;
        }
        UUID me = currentUser.employeeId().orElse(null);
        return me != null && can(project, ProjectAction.CREATE_TASK)
                && (me.equals(task.getAssigneeEmployeeId()) || me.equals(task.getReporterEmployeeId()));
    }

    public void requireEdit(Project project, Task task) {
        require(project, ProjectAction.VIEW_TASK_CONTENT);
        requireOpen(project);
        if (!canEdit(project, task)) {
            throw new BusinessException(ErrorCode.PROJECT_ACTION_FORBIDDEN);
        }
    }

    public TaskCan taskCan(Project project, Task task) {
        boolean open = !project.isClosed();
        boolean edit = open && canEdit(project, task);
        boolean any = open && can(project, ProjectAction.EDIT_ANY_TASK);
        return new TaskCan(edit, edit && (task.getStatus() != TaskStatus.CANCELLED || any), any,
                any && task.getStatus() == TaskStatus.TODO && task.getLoggedMinutes() == 0, edit,
                open && can(project, ProjectAction.COMMENT),
                open && can(project, ProjectAction.LOG_WORK));
    }

    // Người chưa rời dự án, gồm cả PM và người quan sát.
    public List<ProjectMember> currentMembers(UUID projectId) {
        LocalDate today = today();
        return memberRepository.findAllByProjectId(projectId).stream().filter(row -> row.isCurrentOn(today)).toList();
    }

    // PM và thành viên còn làm ở công ty: người quan sát không nhận việc, người đã nghỉ việc không tính năng lực.
    public List<ProjectMember> workers(UUID projectId) {
        List<ProjectMember> rows = currentMembers(projectId).stream()
                .filter(row -> row.getRole() != ProjectRole.OBSERVER).toList();
        Set<UUID> working = people.summaries(rows.stream().map(ProjectMember::getEmployeeId).toList()).stream()
                .filter(ProjectPeople::isWorking).map(EmployeeSummary::id).collect(Collectors.toSet());
        return rows.stream().filter(row -> working.contains(row.getEmployeeId())).toList();
    }

    // Vai trò đúng ngày đó, dùng cho hành động gắn với một ngày như log giờ.
    public Optional<ProjectRole> roleOn(UUID projectId, UUID employeeId, LocalDate day) {
        return accessService.roleOf(projectId, employeeId, day);
    }

    public Optional<ProjectRole> currentRole(UUID projectId, UUID employeeId) {
        return currentMembers(projectId).stream().filter(row -> row.getEmployeeId().equals(employeeId))
                .map(ProjectMember::getRole).min(Comparator.naturalOrder());
    }

    public LocalDate today() {
        return LocalDate.now(clock);
    }

    public static void requireVersion(Long current, Long given) {
        if (!Objects.equals(current, given)) {
            throw new BusinessException(ErrorCode.STALE_VERSION);
        }
    }
}
