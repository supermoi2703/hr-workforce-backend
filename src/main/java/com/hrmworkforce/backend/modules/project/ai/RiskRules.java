package com.hrmworkforce.backend.modules.project.ai;

import com.hrmworkforce.backend.modules.project.dto.AllocationAiDtos.AssistantRisk;
import com.hrmworkforce.backend.modules.project.dto.ProjectDtos.Person;
import com.hrmworkforce.backend.modules.project.dto.TimelineDtos.ProjectTimeline;
import com.hrmworkforce.backend.modules.project.dto.TimelineDtos.TimelinePerson;
import com.hrmworkforce.backend.modules.project.dto.TimelineDtos.TimelineTask;
import com.hrmworkforce.backend.modules.project.enums.WorkloadZone;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Câu "Rủi ro" của trợ lý phân bổ (README module project mục 7.6): chọn việc còn mở đáng lo trên Gantt của dự án. Hàm
 * thuần, chỉ đọc dữ liệu Gantt đã có quyền xem.
 * <ul>
 *     <li>{@code OVERDUE}: đã quá hạn.</li>
 *     <li>{@code ASSIGNEE_RED} / {@code ASSIGNEE_YELLOW}: người làm đang ở vùng đỏ / vàng. Vùng là vùng chung 4 tuần tới
 *     (như tab Thành viên), chưa tính đúng tuần của việc: chỉ là ước chừng.</li>
 *     <li>{@code UNASSIGNED_STARTING}: chưa có người làm mà bắt đầu (hoặc tới hạn) trong {@value #STARTING_DAYS} ngày.</li>
 * </ul>
 * Xếp: quá hạn hoặc người làm đỏ trước, rồi hạn gần trước. Tối đa {@value #MAX_RISKS} việc.
 */
final class RiskRules {

    static final int STARTING_DAYS = 7;
    static final int MAX_RISKS = 20;

    private RiskRules() {
    }

    static List<AssistantRisk> risks(ProjectTimeline timeline, LocalDate today) {
        Map<UUID, TimelinePerson> people = new HashMap<>();
        timeline.people().forEach(person -> people.put(person.person().id(), person));
        LocalDate startingBy = today.plusDays(STARTING_DAYS - 1L);

        List<AssistantRisk> result = new ArrayList<>();
        for (TimelineTask task : timeline.tasks()) {
            if (!task.status().isOpen()) {
                continue;
            }
            List<String> codes = new ArrayList<>();
            if (task.overdue()) {
                codes.add("OVERDUE");
            }
            TimelinePerson assignee = task.assigneeId() == null ? null : people.get(task.assigneeId());
            if (assignee != null && assignee.zone() == WorkloadZone.RED) {
                codes.add("ASSIGNEE_RED");
            } else if (assignee != null && assignee.zone() == WorkloadZone.YELLOW) {
                codes.add("ASSIGNEE_YELLOW");
            }
            LocalDate begins = task.start() != null ? task.start() : task.end();
            if (task.assigneeId() == null && begins != null && !begins.isAfter(startingBy)) {
                codes.add("UNASSIGNED_STARTING");
            }
            if (!codes.isEmpty()) {
                Person person = assignee == null ? null : assignee.person();
                result.add(new AssistantRisk(task.id(), task.key(), task.title(), person, task.start(), task.end(),
                        List.copyOf(codes)));
            }
        }
        result.sort(Comparator.comparing((AssistantRisk risk) -> !severe(risk))
                .thenComparing(AssistantRisk::end, Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparing(AssistantRisk::key, Comparator.nullsLast(Comparator.naturalOrder())));
        return result.size() > MAX_RISKS ? List.copyOf(result.subList(0, MAX_RISKS)) : result;
    }

    private static boolean severe(AssistantRisk risk) {
        return risk.codes().contains("OVERDUE") || risk.codes().contains("ASSIGNEE_RED");
    }
}
