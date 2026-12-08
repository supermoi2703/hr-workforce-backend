package com.hrmworkforce.backend.modules.project.ai;

import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.AssistantRisk;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import com.hrmworkforce.backend.modules.project.dto.TimelineDtos.ProjectTimeline;
import com.hrmworkforce.backend.modules.project.dto.TimelineDtos.TimelinePerson;
import com.hrmworkforce.backend.modules.project.dto.TimelineDtos.TimelineTask;
import com.hrmworkforce.backend.modules.project.enums.ProjectRole;
import com.hrmworkforce.backend.modules.project.enums.TaskStatus;
import com.hrmworkforce.backend.modules.project.enums.WorkloadZone;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** Câu "Rủi ro": việc còn mở quá hạn, người làm đỏ / vàng, chưa có người làm mà sắp bắt đầu. */
class RiskRulesTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 26);

    private final TimelinePerson red = person("Đỏ", WorkloadZone.RED);
    private final TimelinePerson yellow = person("Vàng", WorkloadZone.YELLOW);
    private final TimelinePerson green = person("Xanh", WorkloadZone.GREEN);
    private final TimelinePerson hidden = person("Ẩn", null);

    @Test
    void picksOpenTasksAtRiskAndPutsTheSevereOnesFirst() {
        List<TimelineTask> tasks = List.of(
                task("P-1", green, TaskStatus.IN_PROGRESS, TODAY, TODAY.plusDays(10), false),
                task("P-2", yellow, TaskStatus.TODO, TODAY, TODAY.plusDays(3), false),
                task("P-3", red, TaskStatus.TODO, TODAY.plusDays(2), TODAY.plusDays(20), false),
                task("P-4", green, TaskStatus.IN_PROGRESS, TODAY.minusDays(9), TODAY.minusDays(2), true),
                task("P-5", null, TaskStatus.TODO, TODAY.plusDays(4), TODAY.plusDays(9), false),
                task("P-6", null, TaskStatus.TODO, TODAY.plusDays(12), TODAY.plusDays(15), false),
                task("P-7", red, TaskStatus.DONE, TODAY, TODAY.plusDays(1), false),
                task("P-8", hidden, TaskStatus.TODO, TODAY, TODAY.plusDays(2), false));

        List<AssistantRisk> risks = RiskRules.risks(timeline(tasks), TODAY);

        // Quá hạn / người làm đỏ trước (theo hạn), rồi vàng và chưa có người làm (theo hạn)
        assertThat(risks).extracting(AssistantRisk::key).containsExactly("P-4", "P-3", "P-2", "P-5");
        assertThat(risks.get(0).codes()).containsExactly("OVERDUE");
        assertThat(risks.get(1).codes()).containsExactly("ASSIGNEE_RED");
        assertThat(risks.get(1).assignee().fullName()).isEqualTo("Đỏ");
        assertThat(risks.get(2).codes()).containsExactly("ASSIGNEE_YELLOW");
        assertThat(risks.get(3).codes()).containsExactly("UNASSIGNED_STARTING");
        assertThat(risks.get(3).assignee()).isNull();
    }

    @Test
    void keepsAtMostTwentyTasks() {
        List<TimelineTask> tasks = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            tasks.add(task("Q-" + i, null, TaskStatus.TODO, TODAY, TODAY.plusDays(i), false));
        }

        assertThat(RiskRules.risks(timeline(tasks), TODAY)).hasSize(RiskRules.MAX_RISKS);
    }

    private ProjectTimeline timeline(List<TimelineTask> tasks) {
        return new ProjectTimeline(TODAY.minusDays(7), TODAY.plusDays(28), TODAY, List.of(),
                List.of(red, yellow, green, hidden), tasks, 0);
    }

    private static TimelinePerson person(String name, WorkloadZone zone) {
        return new TimelinePerson(new Person(UUID.randomUUID(), name, name, null), ProjectRole.MEMBER, zone, 1, 480);
    }

    private static TimelineTask task(String key, TimelinePerson assignee, TaskStatus status, LocalDate start,
                                     LocalDate end, boolean overdue) {
        return new TimelineTask(UUID.randomUUID(), key, "Việc " + key, status,
                assignee == null ? null : assignee.person().id(), null, null, null, start, end, false, false, 480, 0,
                480, overdue);
    }
}
