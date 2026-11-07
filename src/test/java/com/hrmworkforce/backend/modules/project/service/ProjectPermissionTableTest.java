package com.hrmworkforce.backend.modules.project.service;

import com.hrmworkforce.backend.modules.project.enums.ProjectAction;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Chạy qua mọi ô của bảng quyền (README module mục 3). Sửa bảng phải sửa test này cùng lúc.
 */
class ProjectPermissionTableTest {

    @ParameterizedTest(name = "{0} = {1}")
    @CsvSource({
            "VIEW_TASK_CONTENT, PM MEMBER OBSERVER OWNER_HEAD DIRECTOR ADMIN",
            "VIEW_ALLOCATION,   PM OWNER_HEAD DIRECTOR ADMIN ALLOCATION_READER",
            "EDIT_DETAILS,      PM OWNER_HEAD DIRECTOR ADMIN",
            "MANAGE_SETTINGS,   OWNER_HEAD DIRECTOR ADMIN",
            "MANAGE_OBSERVERS,  PM OWNER_HEAD DIRECTOR ADMIN",
            "CLOSE,             OWNER_HEAD DIRECTOR ADMIN",
            "MANAGE_MEMBERS,    PM OWNER_HEAD DIRECTOR ADMIN",
            "CREATE_TASK,       PM MEMBER OWNER_HEAD DIRECTOR ADMIN",
            "EDIT_ANY_TASK,     PM OWNER_HEAD DIRECTOR ADMIN",
            "COMMENT,           PM MEMBER OBSERVER OWNER_HEAD DIRECTOR ADMIN",
            "MANAGE_SPRINT,     PM OWNER_HEAD DIRECTOR ADMIN",
            "LOG_WORK,          PM MEMBER"
    })
    void onlyTheListedActorsCanDoTheAction(ProjectAction action, String expected) {
        Set<ProjectActor> allowed = Arrays.stream(expected.split(" "))
                .map(ProjectActor::valueOf)
                .collect(Collectors.toSet());

        for (ProjectActor actor : ProjectActor.values()) {
            assertThat(ProjectPermissionTable.allows(action, Set.of(actor)))
                    .as("%s on %s", actor, action)
                    .isEqualTo(allowed.contains(actor));
        }
    }

    @ParameterizedTest
    @CsvSource({"VIEW_TASK_CONTENT", "VIEW_ALLOCATION", "EDIT_DETAILS", "MANAGE_SETTINGS", "MANAGE_OBSERVERS", "CLOSE"})
    void someoneWithNoStandingCanDoNothing(ProjectAction action) {
        assertThat(ProjectPermissionTable.allows(action, Set.of())).isFalse();
    }

    @org.junit.jupiter.api.Test
    void aPersonWithSeveralStandingsGetsTheUnion() {
        assertThat(ProjectPermissionTable.allowedActions(Set.of(ProjectActor.MEMBER, ProjectActor.ALLOCATION_READER)))
                .containsExactlyInAnyOrder(ProjectAction.VIEW_TASK_CONTENT, ProjectAction.VIEW_ALLOCATION,
                        ProjectAction.CREATE_TASK, ProjectAction.COMMENT, ProjectAction.LOG_WORK);
    }
}
