package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.common.exception.BusinessException;
import com.hrmworkforce.backend.common.exception.ErrorCode;
import com.hrmworkforce.backend.common.security.CurrentUserProvider;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.ProjectCan;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.TaskCan;
import com.hrmworkforce.backend.modules.project.entity.Project;
import com.hrmworkforce.backend.modules.project.entity.ProjectMember;
import com.hrmworkforce.backend.modules.project.entity.Task;
import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.enums.ProjectStatus;
import com.hrmworkforce.backend.modules.project.enums.TaskStatus;
import com.hrmworkforce.backend.modules.project.repository.ProjectMemberRepository;
import com.hrmworkforce.backend.modules.project.repository.ProjectRepository;
import com.hrmworkforce.backend.modules.project.service.ProjectPermissions.Actor;
import com.hrmworkforce.backend.modules.user.constant.PermissionCodes;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Objects;
import java.util.UUID;

/*
 Trục quyền theo dự án. Không được xem → 404 (không lộ dự án tồn tại); xem được mà không được làm → 403.
 */
@Service
@RequiredArgsConstructor
public class ProjectAccessService {

    private final CurrentUserProvider currentUser;
    private final ProjectRepository projectRepository;
    private final ProjectMemberRepository memberRepository;

    public Project load(UUID projectId) {
        return projectRepository.findById(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PROJECT_NOT_FOUND));
    }

    public Actor actorOn(Project project) {
        UUID me = currentUser.employeeId().orElse(null);
        ProjectRole role = me == null ? null : memberRepository
                .findByProjectIdAndEmployeeIdAndLeftOnIsNull(project.getId(), me)
                .map(ProjectMember::getRole).orElse(null);
        return new Actor(role, me != null && me.equals(project.getOwnerEmployeeId()),
                currentUser.hasPermission(PermissionCodes.PROJECT_READ_ALL),
                currentUser.hasPermission(PermissionCodes.PROJECT_ADMIN));
    }

    public boolean seesAllProjects() {
        return currentUser.hasPermission(PermissionCodes.PROJECT_READ_ALL)
                || currentUser.hasPermission(PermissionCodes.PROJECT_ADMIN);
    }

    public boolean can(Project project, ProjectAction action) {
        return ProjectPermissions.allows(actorOn(project), action);
    }

    public void require(Project project, ProjectAction action) {
        Actor actor = actorOn(project);
        if (!ProjectPermissions.allows(actor, ProjectAction.VIEW_PROJECT)) {
            throw new BusinessException(ErrorCode.PROJECT_NOT_FOUND);
        }
        if (ProjectPermissions.allows(actor, action)) {
            return;
        }
        // Xem được dự án nhưng không được đọc nội dung việc: coi như việc không tồn tại.
        throw new BusinessException(action == ProjectAction.VIEW_TASKS ? ErrorCode.PROJECT_NOT_FOUND : ErrorCode.FORBIDDEN);
    }

    // Thao tác ghi: dự án đã đóng thì không làm được.
    public void requireWrite(Project project, ProjectAction action) {
        require(project, action);
        requireOpen(project);
    }

    public void requireOpen(Project project) {
        if (project.getStatus() == ProjectStatus.CLOSED) {
            throw new BusinessException(ErrorCode.PROJECT_CLOSED);
        }
    }

    // Thành viên sửa được việc mình tạo hoặc được giao; PM, người tạo dự án, admin sửa được mọi việc.
    public boolean canEdit(Project project, Task task) {
        Actor actor = actorOn(project);
        if (ProjectPermissions.allows(actor, ProjectAction.EDIT_ANY_TASK)) {
            return true;
        }
        UUID me = currentUser.employeeId().orElse(null);
        return me != null && ProjectPermissions.allows(actor, ProjectAction.CREATE_TASK)
                && (me.equals(task.getAssigneeEmployeeId()) || me.equals(task.getReporterEmployeeId()));
    }

    public void requireEdit(Project project, Task task) {
        require(project, ProjectAction.VIEW_TASKS);
        requireOpen(project);
        if (!canEdit(project, task)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }

    public ProjectCan projectCan(Project project) {
        Actor a = actorOn(project);
        boolean open = project.getStatus() != ProjectStatus.CLOSED;
        return new ProjectCan(
                ProjectPermissions.allows(a, ProjectAction.VIEW_TASKS),
                ProjectPermissions.allows(a, ProjectAction.MANAGE_PROJECT),
                open && ProjectPermissions.allows(a, ProjectAction.MANAGE_MEMBERS),
                open && ProjectPermissions.allows(a, ProjectAction.CREATE_TASK),
                open && ProjectPermissions.allows(a, ProjectAction.EDIT_ANY_TASK),
                open && ProjectPermissions.allows(a, ProjectAction.MANAGE_SPRINT),
                open && ProjectPermissions.allows(a, ProjectAction.LOG_WORK));
    }

    public TaskCan taskCan(Project project, Task task) {
        Actor a = actorOn(project);
        boolean open = project.getStatus() != ProjectStatus.CLOSED;
        boolean edit = open && canEdit(project, task);
        boolean any = open && ProjectPermissions.allows(a, ProjectAction.EDIT_ANY_TASK);
        return new TaskCan(edit, edit && (task.getStatus() != TaskStatus.CANCELLED || any), any,
                any && task.getLoggedMinutes() == 0, edit,
                open && ProjectPermissions.allows(a, ProjectAction.COMMENT),
                open && ProjectPermissions.allows(a, ProjectAction.LOG_WORK));
    }

    public static void requireVersion(Long current, Long given) {
        if (!Objects.equals(current, given)) {
            throw new BusinessException(ErrorCode.STALE_VERSION);
        }
    }
}
