package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.service.ProjectPermissions.Actor;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

// Từng cột của bảng quyền trong đặc tả mục 3.2.
class ProjectPermissionsTest {

    private static final Actor PM = new Actor(ProjectRole.PM, false, false, false);
    private static final Actor OWNER = new Actor(null, true, false, false);
    private static final Actor MEMBER = new Actor(ProjectRole.MEMBER, false, false, false);
    private static final Actor VIEWER = new Actor(ProjectRole.VIEWER, false, false, false);
    private static final Actor READ_ALL = new Actor(null, false, true, false);
    private static final Actor ADMIN = new Actor(null, false, true, true);
    private static final Actor STRANGER = new Actor(null, false, false, false);

    @Test
    void pmDoesEverything() {
        for (ProjectAction action : ProjectAction.values()) {
            assertThat(ProjectPermissions.allows(PM, action)).isTrue();
        }
    }

    @Test
    void ownerManagesButDoesNotLogWork() {
        assertThat(ProjectPermissions.allows(OWNER, ProjectAction.MANAGE_MEMBERS)).isTrue();
        assertThat(ProjectPermissions.allows(OWNER, ProjectAction.LOG_WORK)).isFalse();
    }

    @Test
    void memberWorksOnTasksButDoesNotManage() {
        assertThat(ProjectPermissions.allows(MEMBER, ProjectAction.CREATE_TASK)).isTrue();
        assertThat(ProjectPermissions.allows(MEMBER, ProjectAction.LOG_WORK)).isTrue();
        assertThat(ProjectPermissions.allows(MEMBER, ProjectAction.EDIT_ANY_TASK)).isFalse();
        assertThat(ProjectPermissions.allows(MEMBER, ProjectAction.MANAGE_MEMBERS)).isFalse();
        assertThat(ProjectPermissions.allows(MEMBER, ProjectAction.MANAGE_SPRINT)).isFalse();
    }

    @Test
    void viewerOnlyReadsAndComments() {
        assertThat(ProjectPermissions.allows(VIEWER, ProjectAction.VIEW_TASKS)).isTrue();
        assertThat(ProjectPermissions.allows(VIEWER, ProjectAction.COMMENT)).isTrue();
        assertThat(ProjectPermissions.allows(VIEWER, ProjectAction.CREATE_TASK)).isFalse();
        assertThat(ProjectPermissions.allows(VIEWER, ProjectAction.LOG_WORK)).isFalse();
    }

    @Test
    void readAllSeesProjectButNotTaskContent() {
        assertThat(ProjectPermissions.allows(READ_ALL, ProjectAction.VIEW_PROJECT)).isTrue();
        assertThat(ProjectPermissions.allows(READ_ALL, ProjectAction.VIEW_TASKS)).isFalse();
    }

    @Test
    void adminManagesButDoesNotLogWork() {
        assertThat(ProjectPermissions.allows(ADMIN, ProjectAction.VIEW_TASKS)).isTrue();
        assertThat(ProjectPermissions.allows(ADMIN, ProjectAction.MANAGE_PROJECT)).isTrue();
        assertThat(ProjectPermissions.allows(ADMIN, ProjectAction.LOG_WORK)).isFalse();
    }

    @Test
    void strangerHasNothing() {
        for (ProjectAction action : ProjectAction.values()) {
            assertThat(ProjectPermissions.allows(STRANGER, action)).isFalse();
        }
    }
}
