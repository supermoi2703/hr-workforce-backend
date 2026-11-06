package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;

import java.util.EnumSet;
import java.util.Set;

/*
 Bảng quyền trong dự án (đặc tả mục 3.2). Đây là chỗ duy nhất định nghĩa bảng này: hàm thuần, không đọc DB.
 */
public final class ProjectPermissions {

    private static final Set<ProjectAction> MEMBER = EnumSet.of(ProjectAction.VIEW_PROJECT, ProjectAction.VIEW_TASKS,
            ProjectAction.CREATE_TASK, ProjectAction.COMMENT);
    private static final Set<ProjectAction> VIEWER = EnumSet.of(ProjectAction.VIEW_PROJECT, ProjectAction.VIEW_TASKS,
            ProjectAction.COMMENT);

    private ProjectPermissions() {
    }

    // role = vai trò đang hiệu lực (null nếu không ở trong dự án); owner = người tạo dự án.
    public record Actor(ProjectRole role, boolean owner, boolean readAll, boolean admin) {
    }

    public static boolean allows(Actor actor, ProjectAction action) {
        if (action == ProjectAction.LOG_WORK) {
            return actor.role() == ProjectRole.PM || actor.role() == ProjectRole.MEMBER;
        }
        if (actor.admin() || actor.owner() || actor.role() == ProjectRole.PM) {
            return true;
        }
        if (actor.role() == ProjectRole.MEMBER) {
            return MEMBER.contains(action);
        }
        if (actor.role() == ProjectRole.VIEWER) {
            return VIEWER.contains(action);
        }
        return actor.readAll() && action == ProjectAction.VIEW_PROJECT;
    }
}
