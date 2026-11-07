package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.project.enums.ProjectAction;

import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

import static com.hrmworkforce.backend.modules.project.service.ProjectActor.ADMIN;
import static com.hrmworkforce.backend.modules.project.service.ProjectActor.ALLOCATION_READER;
import static com.hrmworkforce.backend.modules.project.service.ProjectActor.DIRECTOR;
import static com.hrmworkforce.backend.modules.project.service.ProjectActor.MEMBER;
import static com.hrmworkforce.backend.modules.project.service.ProjectActor.OBSERVER;
import static com.hrmworkforce.backend.modules.project.service.ProjectActor.OWNER_HEAD;
import static com.hrmworkforce.backend.modules.project.service.ProjectActor.PM;

/**
 * Bảng quyền trong dự án: chỗ duy nhất quyết định ai được làm gì. Cố định trong code, không cấu hình theo dự án.
 * Giải thích từng ô: README module mục 3.
 */
final class ProjectPermissionTable {

    private static final Map<ProjectAction, Set<ProjectActor>> TABLE = Map.ofEntries(
            Map.entry(ProjectAction.VIEW_TASK_CONTENT, Set.of(PM, MEMBER, OBSERVER, OWNER_HEAD, DIRECTOR, ADMIN)),
            Map.entry(ProjectAction.VIEW_ALLOCATION, Set.of(PM, OWNER_HEAD, DIRECTOR, ADMIN, ALLOCATION_READER)),
            Map.entry(ProjectAction.EDIT_DETAILS, Set.of(PM, OWNER_HEAD, DIRECTOR, ADMIN)),
            Map.entry(ProjectAction.MANAGE_SETTINGS, Set.of(OWNER_HEAD, DIRECTOR, ADMIN)),
            Map.entry(ProjectAction.MANAGE_OBSERVERS, Set.of(PM, OWNER_HEAD, DIRECTOR, ADMIN)),
            Map.entry(ProjectAction.CLOSE, Set.of(OWNER_HEAD, DIRECTOR, ADMIN)),
            Map.entry(ProjectAction.MANAGE_MEMBERS, Set.of(PM, OWNER_HEAD, DIRECTOR, ADMIN)),
            Map.entry(ProjectAction.CREATE_TASK, Set.of(PM, MEMBER, OWNER_HEAD, DIRECTOR, ADMIN)),
            Map.entry(ProjectAction.EDIT_ANY_TASK, Set.of(PM, OWNER_HEAD, DIRECTOR, ADMIN)),
            Map.entry(ProjectAction.COMMENT, Set.of(PM, MEMBER, OBSERVER, OWNER_HEAD, DIRECTOR, ADMIN)),
            Map.entry(ProjectAction.MANAGE_SPRINT, Set.of(PM, OWNER_HEAD, DIRECTOR, ADMIN)),
            Map.entry(ProjectAction.LOG_WORK, Set.of(PM, MEMBER)));

    private ProjectPermissionTable() {
    }

    static boolean allows(ProjectAction action, Set<ProjectActor> actors) {
        return actors.stream().anyMatch(TABLE.get(action)::contains);
    }

    static Set<ProjectAction> allowedActions(Set<ProjectActor> actors) {
        Set<ProjectAction> allowed = EnumSet.noneOf(ProjectAction.class);
        for (ProjectAction action : ProjectAction.values()) {
            if (allows(action, actors)) {
                allowed.add(action);
            }
        }
        return allowed;
    }
}
